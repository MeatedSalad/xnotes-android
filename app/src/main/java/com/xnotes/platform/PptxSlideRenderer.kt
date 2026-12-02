package com.xnotes.platform

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class RenderedPptxSlide(val file: File, val width: Int, val height: Int)

/** Renders a selected deck locally, one slide at a time, into canvas-ready PNGs. */
internal class PptxSlideRenderer(
    context: Context,
    private val webView: WebView,
) {
    private val appContext = context.applicationContext

    suspend fun render(
        sourceUri: String,
        outputDirectory: File,
        onProgress: (completed: Int, total: Int) -> Unit,
    ): List<RenderedPptxSlide> {
        val staged = stage(Uri.parse(sourceUri))
        return try {
            withTimeout(RENDER_TIMEOUT_MS) {
                withContext(Dispatchers.Main.immediate) {
                    suspendCancellableCoroutine { continuation ->
                        val session = Session(staged, outputDirectory, continuation, onProgress)
                        webView.settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            allowFileAccessFromFileURLs = false
                            allowUniversalAccessFromFileURLs = false
                            javaScriptCanOpenWindowsAutomatically = false
                            setSupportZoom(false)
                            builtInZoomControls = false
                            displayZoomControls = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        }
                        webView.setBackgroundColor(Color.WHITE)
                        webView.addJavascriptInterface(session, BRIDGE_NAME)
                        webView.webViewClient = session.localAssetClient()
                        continuation.invokeOnCancellation {
                            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) session.cancel()
                            else webView.post { session.cancel() }
                        }
                        webView.loadUrl(ASSET_URL)
                    }
                }
            }
        } catch (failure: Throwable) {
            staged.delete()
            throw failure
        }
    }

    private suspend fun stage(uri: Uri): File {
        val created = AtomicReference<File?>(null)
        return try {
            withContext(Dispatchers.IO) {
                val file = File.createTempFile("pptx-import-", ".pptx", appContext.cacheDir)
                created.set(file)
                try {
                    val input = appContext.contentResolver.openInputStream(uri)
                        ?: throw IllegalArgumentException("The presentation could not be opened.")
                    input.use { source ->
                        FileOutputStream(file).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            while (true) {
                                val count = source.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > MAX_FILE_BYTES) {
                                    throw IllegalArgumentException("This presentation is larger than the 128 MB import limit.")
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    if (file.length() < 4L) throw IllegalArgumentException("The selected presentation is empty.")
                    file
                } catch (failure: Throwable) {
                    file.delete()
                    throw failure
                }
            }
        } catch (failure: Throwable) {
            created.get()?.delete()
            throw failure
        }
    }

    private inner class Session(
        private val stagedFile: File,
        private val outputDirectory: File,
        private val continuation: CancellableContinuation<List<RenderedPptxSlide>>,
        private val onProgress: (Int, Int) -> Unit,
    ) {
        private val slides = mutableListOf<RenderedPptxSlide>()
        private var total = 0
        @Volatile
        private var finished = false
        private var pageStarted = false
        private var pendingPng: PngTransfer? = null
        private var totalOutputBytes = 0L

        fun localAssetClient() = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse =
                intercept(request.url.toString())

            @Suppress("DEPRECATION")
            override fun shouldInterceptRequest(view: WebView?, url: String): WebResourceResponse = intercept(url)

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (finished || pageStarted || url != ASSET_URL) return
                pageStarted = true
                webView.evaluateJavascript("window.XNotesPptx && window.XNotesPptx.start(${stagedFile.length()})", null)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError,
            ) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame) fail(IllegalStateException("The offline PowerPoint renderer could not be loaded."))
            }
        }

        private fun intercept(address: String): WebResourceResponse {
            val uri = runCatching { Uri.parse(address) }.getOrNull()
            if (uri?.host != ASSET_HOST) return blockedResponse()
            val assetPath = uri.path.orEmpty().removePrefix("/assets/")
            val asset = when (assetPath) {
                "pptx/index.html", "pptx/pptx-import.js", "pptx/pptx-renderer.js" -> assetPath
                else -> return blockedResponse()
            }
            val mime = when (asset.substringAfterLast('.')) {
                "html" -> "text/html"
                "js" -> "application/javascript"
                else -> "application/octet-stream"
            }
            val headers = mapOf("Access-Control-Allow-Origin" to "https://$ASSET_HOST")
            return try {
                WebResourceResponse(mime, "UTF-8", 200, "OK", headers, appContext.assets.open(asset))
            } catch (_: Exception) {
                blockedResponse()
            }
        }

        @JavascriptInterface
        fun readDocumentChunk(offset: Int, requested: Int): String {
            if (offset < 0 || requested !in 1..MAX_CHUNK_BYTES || offset.toLong() + requested > stagedFile.length()) return ""
            return try {
                val bytes = ByteArray(requested)
                RandomAccessFile(stagedFile, "r").use { input ->
                    input.seek(offset.toLong())
                    input.readFully(bytes)
                }
                Base64.encodeToString(bytes, Base64.NO_WRAP)
            } catch (_: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun onDeckLoaded(slideCount: Int) {
            webView.post {
                if (finished) return@post
                if (slideCount !in 1..MAX_SLIDES) {
                    fail(IllegalArgumentException("This presentation must contain between 1 and $MAX_SLIDES slides."))
                    return@post
                }
                total = slideCount
                onProgress(0, total)
            }
        }

        @Synchronized
        @JavascriptInterface
        fun beginPngSlide(index: Int, width: Int, height: Int, encodedLength: Int) {
            if (finished) return
            try {
                require(index == slides.size) { "The presentation returned slides out of order." }
                require(pendingPng == null) { "A previous slide image is still being transferred." }
                require(width in 1..MAX_OUTPUT_EDGE && height in 1..MAX_OUTPUT_EDGE) { "Slide ${index + 1} has invalid image dimensions." }
                require(width.toLong() * height <= MAX_OUTPUT_PIXELS) { "Slide ${index + 1} is too large to import." }
                require(encodedLength in 4..MAX_PNG_BASE64_CHARS) { "Slide ${index + 1} produced an invalid image." }
                val file = File.createTempFile("pptx-slide-", ".png", outputDirectory)
                pendingPng = PngTransfer(index, width, height, encodedLength, file, FileOutputStream(file))
            } catch (failure: Throwable) {
                abortPngTransferLocked()
                webView.post { if (!finished) fail(failure) }
            }
        }

        @Synchronized
        @JavascriptInterface
        fun appendPngSlide(index: Int, offset: Int, chunk: String) {
            if (finished) return
            try {
                val transfer = checkNotNull(pendingPng) { "The slide image transfer was not started." }
                require(index == transfer.index && offset == transfer.charactersWritten) { "The slide image arrived out of order." }
                require(chunk.isNotEmpty() && chunk.length % 4 == 0) { "The slide image chunk is incomplete." }
                require(transfer.charactersWritten + chunk.length <= transfer.encodedLength) { "The slide image is larger than expected." }
                transfer.stream.write(Base64.decode(chunk, Base64.NO_WRAP))
                transfer.charactersWritten += chunk.length
            } catch (failure: Throwable) {
                abortPngTransferLocked()
                webView.post { if (!finished) fail(failure) }
            }
        }

        @Synchronized
        @JavascriptInterface
        fun finishPngSlide(index: Int, encodedLength: Int) {
            if (finished) return
            try {
                val transfer = checkNotNull(pendingPng) { "The slide image transfer was not started." }
                require(index == transfer.index && encodedLength == transfer.encodedLength && transfer.charactersWritten == encodedLength) {
                    "Slide ${index + 1} arrived incomplete."
                }
                transfer.stream.flush()
                transfer.stream.close()
                require(transfer.file.length() in 8..MAX_PNG_BYTES) { "Slide ${index + 1} produced an invalid image." }
                require(totalOutputBytes + transfer.file.length() <= MAX_TOTAL_OUTPUT_BYTES) {
                    "This presentation renders to more than the 256 MB canvas import limit. Split it into smaller files and try again."
                }
                val signature = ByteArray(PNG_SIGNATURE.size)
                FileInputStream(transfer.file).use { input -> require(input.read(signature) == signature.size && signature.contentEquals(PNG_SIGNATURE)) {
                    "Slide ${index + 1} could not be converted into a PNG image."
                } }
                pendingPng = null
                totalOutputBytes += transfer.file.length()
                webView.post {
                    if (finished) {
                        transfer.file.delete()
                        return@post
                    }
                    slides += RenderedPptxSlide(transfer.file, transfer.width, transfer.height)
                    onProgress(slides.size, total)
                    webView.evaluateJavascript("window.XNotesPptx && window.XNotesPptx.slideSaved(${transfer.index})", null)
                }
            } catch (failure: Throwable) {
                abortPngTransferLocked()
                webView.post { if (!finished) fail(failure) }
            }
        }

        private fun abortPngTransferLocked() {
            pendingPng?.let { transfer ->
                runCatching { transfer.stream.close() }
                transfer.file.delete()
            }
            pendingPng = null
        }

        @JavascriptInterface
        fun onAllSlidesSaved(slideCount: Int) {
            webView.post {
                if (finished) return@post
                if (slideCount != total || slides.size != total) {
                    fail(IllegalStateException("Not all presentation slides were imported."))
                } else {
                    finishSuccess()
                }
            }
        }

        @JavascriptInterface
        fun onError(message: String?) {
            android.util.Log.e(TAG, "Renderer error: $message")
            webView.post {
                if (!finished) fail(IllegalArgumentException(message?.take(300).orEmpty().ifBlank { "This PowerPoint file could not be rendered." }))
            }
        }

        fun cancel() {
            android.util.Log.w(TAG, "Import cancelled")
            if (finished) return
            finished = true
            synchronized(this) { abortPngTransferLocked() }
            clean(deleteSlides = true)
        }

        private fun finishSuccess() {
            if (finished) return
            finished = true
            val result = slides.toList()
            clean(deleteSlides = false)
            if (continuation.isActive) continuation.resume(result)
        }

        private fun fail(failure: Throwable) {
            android.util.Log.e(TAG, "Import failed", failure)
            if (finished) return
            finished = true
            clean(deleteSlides = true)
            if (continuation.isActive) continuation.resumeWithException(failure)
        }

        @Synchronized
        private fun clean(deleteSlides: Boolean) {
            abortPngTransferLocked()
            webView.removeJavascriptInterface(BRIDGE_NAME)
            webView.stopLoading()
            webView.webViewClient = WebViewClient()
            webView.loadUrl("about:blank")
            stagedFile.delete()
            if (deleteSlides) slides.forEach { it.file.delete() }
            slides.clear()
        }
    }

    private data class PngTransfer(
        val index: Int,
        val width: Int,
        val height: Int,
        val encodedLength: Int,
        val file: File,
        val stream: FileOutputStream,
        var charactersWritten: Int = 0,
    )

    private fun blockedResponse() = WebResourceResponse(
        "text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)),
    )

    private companion object {
        const val TAG = "PptxSlideRenderer"
        const val ASSET_HOST = "xnotes.local"
        const val ASSET_URL = "https://$ASSET_HOST/assets/pptx/index.html"
        const val BRIDGE_NAME = "XNotesNative"
        const val MAX_FILE_BYTES = 128L * 1024L * 1024L
        const val MAX_CHUNK_BYTES = 128 * 1024
        const val MAX_SLIDES = 200
        const val MAX_OUTPUT_EDGE = 2560
        const val MAX_OUTPUT_PIXELS = 16_000_000L
        const val MAX_PNG_BYTES = 48L * 1024L * 1024L
        const val MAX_TOTAL_OUTPUT_BYTES = 256L * 1024L * 1024L
        const val MAX_PNG_BASE64_CHARS = 4 * (MAX_PNG_BYTES / 3).toInt()
        const val RENDER_TIMEOUT_MS = 5 * 60_000L
        val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
    }
}
