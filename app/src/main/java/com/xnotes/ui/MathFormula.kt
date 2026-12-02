package com.xnotes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.xnotes.core.model.Rgba
import com.hrm.latex.renderer.editor.CursorCalculator
import com.xnotes.platform.AndroidText
import com.xnotes.platform.MathCursorLayout
import com.xnotes.platform.MathCursorNodeBox
import com.xnotes.platform.MathRendering
import kotlin.math.abs
import androidx.compose.foundation.gestures.detectTapGestures
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Native, editable typesetting for calculator input; the parser syntax is never shown to the user. */
@Composable
internal fun MathFormulaPreview(
    source: String,
    cursor: Int,
    cursorAffinity: MathCursorAffinity = MathCursorAffinity.INNER,
    onCursorMove: (Int, MathCursorAffinity) -> Unit,
    onCursorPositions: (List<MathCursorStop>) -> Unit = {},
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 22.sp,
    color: Color = LocalPalette.current.text.toComposeColor(),
) {
    val formula = remember(source) { MathVisualParser(source).parse() }
    val slotOffsets = remember(formula) { formula.placeholderOffsets() }
    val serialized = remember(formula) { formula.toLatexSource() }
    val latex = serialized.latex
    val cursorStops = remember(source) { mathCursorStops(source) }
    val density = LocalDensity.current
    val renderSizePt = mathPreviewSizePt(fontSize, density)
    val latestCursorPositionCallback by rememberUpdatedState(onCursorPositions)
    val cursorColor = LocalPalette.current.accent.toComposeColor()
    val renderColor = color.toArgb().let { argb ->
        Rgba((argb shr 16) and 0xff, (argb shr 8) and 0xff, argb and 0xff)
    }

    // Measure once per expression. Reusing this exact layout for both drawing and cursor mapping
    // keeps the formula, caret, and hit targets in sync without doing a second layout on every draw.
    val syncLayout = remember(latex, renderSizePt, renderColor) {
        runCatching { MathRendering.measureWithCursorMap(latex, sizePt = renderSizePt, display = false, color = renderColor) }.getOrNull()
    }
    // Only if the native engine was not ready yet: wait for it off the main thread, once.
    var lateLayout by remember(latex, renderSizePt, renderColor) { mutableStateOf<MathCursorLayout?>(null) }
    if (syncLayout == null) {
        LaunchedEffect(latex, renderSizePt, renderColor) {
            lateLayout = withContext(Dispatchers.Default) {
                runCatching { MathRendering.measureWithCursorMap(latex, sizePt = renderSizePt, display = false, color = renderColor) }.getOrNull()
            }
        }
    }
    val layout = syncLayout ?: lateLayout
    val rootIndexLayouts = remember(serialized, renderSizePt, renderColor) {
        serialized.anchors.asSequence()
            .filter { it.kind == LatexStructureAnchor.Kind.ROOT && it.innerStart >= 0 }
            .associateWith { anchor ->
                val indexLatex = latex.substring(anchor.innerStart, anchor.innerEnd)
                runCatching {
                    MathRendering.measureWithCursorMap(
                        indexLatex, sizePt = renderSizePt * 0.5, display = false, color = renderColor,
                    )
                }.getOrNull()
            }
    }
    // A root is one native layout node, even when its radicand contains a fraction or power.
    // Measure the radicand on its own as well, so those inner cursor rows retain their real y
    // coordinates instead of being stretched across the whole radical glyph.
    val rootRadicandLayouts = remember(serialized, renderSizePt, renderColor) {
        serialized.anchors.asSequence()
            .filter { it.kind == LatexStructureAnchor.Kind.ROOT && it.radicandLatexStart >= 0 }
            .associateWith { anchor ->
                val radicandLatex = latex.substring(anchor.radicandLatexStart, anchor.radicandLatexEnd)
                runCatching {
                    MathRendering.measureWithCursorMap(
                        radicandLatex, sizePt = renderSizePt, display = false, color = renderColor,
                    )
                }.getOrNull()
            }
    }
    val cursorPositions = remember(layout, serialized, cursorStops, source) {
        if (layout == null) emptyList()
        else {
            val resolved = resolveMathCursorStops(serialized, cursorStops, layout, rootIndexLayouts, rootRadicandLayouts)
            val fractionExit = terminalBareFractionExitStop(source, layout)
            if (fractionExit == null) resolved else resolved + fractionExit
        }
    }
    SideEffect { latestCursorPositionCallback(cursorPositions) }
    val scrollState = rememberScrollState()
    var viewportWidthPx by remember { mutableStateOf(0) }
    LaunchedEffect(cursor, cursorAffinity, cursorPositions, viewportWidthPx, layout) {
        if (viewportWidthPx <= 0 || cursorPositions.isEmpty()) return@LaunchedEffect
        val caretX = cursorPositions.firstOrNull { it.offset == cursor && it.affinity == cursorAffinity }?.x
            ?: cursorPositions.firstOrNull { it.offset == cursor }?.x
            ?: return@LaunchedEffect
        val left = scrollState.value
        val right = left + viewportWidthPx
        val target = when {
            caretX < left + 12f -> (caretX - 12f).toInt().coerceAtLeast(0)
            caretX > right - 24f -> (caretX - viewportWidthPx + 24f).toInt().coerceAtLeast(0)
            else -> return@LaunchedEffect
        }
        // Wait for horizontalScroll to measure its updated content width, then move
        // immediately so a quickly typed expression never leaves the caret offscreen.
        withFrameNanos { }
        scrollState.scrollTo(target)
    }

    Row(
        modifier = modifier.fillMaxWidth().onSizeChanged { viewportWidthPx = it.width }.horizontalScroll(scrollState),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val box = layout?.box
        if (box != null && box.width > 0 && box.ascent + box.descent > 0) {
            val width = with(density) { box.width.toFloat().toDp() }
            val height = with(density) { (box.ascent + box.descent).toFloat().toDp() }
            val currentStops = cursorPositions
            Box(
                Modifier.width(width).height(height.coerceAtLeast(24.dp)).pointerInput(source, cursorStops, currentStops) {
                    detectTapGestures { point ->
                        val nearest = currentStops.minByOrNull { stop ->
                            val dx = point.x - stop.x
                            val dy = point.y - (stop.top + stop.bottom) / 2f
                            dx * dx + dy * dy
                        }
                        if (nearest != null) onCursorMove(nearest.offset, nearest.affinity)
                        else if (cursorStops.isNotEmpty()) {
                            val index = (point.x / size.width.coerceAtLeast(1) * cursorStops.size).toInt().coerceIn(cursorStops.indices)
                            cursorStops.getOrNull(index)?.let { onCursorMove(it, MathCursorAffinity.INNER) }
                        }
                    }
                },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    MathRendering.drawVector(drawContext.canvas.nativeCanvas, layout)
                    // The exact stop for this offset; the nearest one only as a fallback.
                    val caret = currentStops.firstOrNull { it.offset == cursor && it.affinity == cursorAffinity }
                        ?: currentStops.firstOrNull { it.offset == cursor }
                        ?: currentStops.minByOrNull { abs(it.offset - cursor) }
                    val caretX = caret?.x?.coerceIn(0f, size.width) ?: size.width
                    // Node boxes carry layout padding (a fraction row's box reaches toward the
                    // bar), so an unclamped caret crosses the bar and neighbouring rows. Cap the
                    // stroke at ~0.8em, centred on the stop — still taller than the glyphs but
                    // clear of the structure's edges.
                    val caretHeight = with(density) { fontSize.toPx() } * 0.8f
                    val stopTop = caret?.top ?: size.height * 0.12f
                    val stopBottom = caret?.bottom ?: size.height * 0.9f
                    val stopHeight = stopBottom - stopTop
                    val drawTop: Float
                    val drawBottom: Float
                    if (stopHeight > caretHeight) {
                        val center = (stopTop + stopBottom) / 2f
                        drawTop = center - caretHeight / 2f
                        drawBottom = center + caretHeight / 2f
                    } else {
                        drawTop = stopTop
                        drawBottom = stopBottom
                    }
                    drawLine(
                        color = cursorColor,
                        start = Offset(caretX, drawTop.coerceIn(0f, size.height)),
                        end = Offset(caretX, drawBottom.coerceIn(0f, size.height)),
                        strokeWidth = 1.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
        } else {
            MathVisual(formula, cursor, source.length, { offset -> onCursorMove(offset, MathCursorAffinity.INNER) }, slotOffsets, fontSize, color)
            if (cursor == source.length && cursor !in slotOffsets) MathCaret(fontSize, color)
        }
    }
}

/** A real LaTeX layout position for one editable source offset, in rendered pixels. */
internal enum class MathCursorAffinity { INNER, OUTSIDE_FRACTION }

internal data class MathCursorStop(
    val offset: Int,
    val x: Float,
    val top: Float,
    val bottom: Float,
    val affinity: MathCursorAffinity = MathCursorAffinity.INNER,
)

/** A second, baseline caret stop after a terminal fraction, sharing its source offset. */
private fun terminalBareFractionExitStop(source: String, layout: MathCursorLayout): MathCursorStop? {
    val offset = mathBareDenominatorRanges(source)
        .firstOrNull { it.last + 1 == source.length }
        ?.last?.plus(1)
        ?: return null
    val formulaHeight = layout.box.height.toFloat()
    val glyphHeight = layout.nodes.asSequence()
        .filter { it.sourceEnd > it.sourceStart && it.sourceEnd - it.sourceStart <= 2 && it.height > 0f }
        .map { it.height }
        .filter { it < formulaHeight * 0.6f }
        .maxOrNull()
        ?: formulaHeight * 0.36f
    val baseline = layout.box.ascent.toFloat()
    return MathCursorStop(
        offset = offset,
        x = layout.box.width.toFloat(),
        top = (baseline - glyphHeight * 0.82f).coerceIn(0f, formulaHeight),
        bottom = (baseline + glyphHeight * 0.18f).coerceIn(0f, formulaHeight),
        affinity = MathCursorAffinity.OUTSIDE_FRACTION,
    )
}

private data class LatexSourceSpan(val latexStart: Int, val latexEnd: Int, val sourceStart: Int, val sourceEnd: Int)
private data class LatexStructureAnchor(
    val offset: Int,
    val latexStart: Int,
    val latexEnd: Int,
    val kind: Kind,
    // For FRACTION: LaTeX offsets just after the numerator and just before the
    // denominator, so the separator caret lands on the bar between the two rows.
    val innerEnd: Int = -1,
    val innerStart: Int = -1,
    // For FRACTION: source ranges of the numerator and denominator, used to keep
    // nested fractions' numerator/denominator carets on their own rows.
    val numStart: Int = -1,
    val numEnd: Int = -1,
    val denStart: Int = -1,
    val denEnd: Int = -1,
    // For ROOT: LaTeX bounds of the radicand, so its caret can be kept on the lower row.
    val radicandLatexStart: Int = -1,
    val radicandLatexEnd: Int = -1,
) {
    enum class Kind { FRACTION, ROOT, TRAILING }
}
private data class MathLatexSource(val latex: String, val spans: List<LatexSourceSpan>, val anchors: List<LatexStructureAnchor>)

private fun resolveMathCursorStops(
    serialized: MathLatexSource,
    cursorOffsets: List<Int>,
    layout: MathCursorLayout,
    rootIndexLayouts: Map<LatexStructureAnchor, MathCursorLayout?>,
    rootRadicandLayouts: Map<LatexStructureAnchor, MathCursorLayout?>,
): List<MathCursorStop> {
    val nodes = layout.nodes
    if (nodes.isEmpty()) return emptyList()
    val formulaWidth = layout.box.width.toFloat()
    val formulaHeight = layout.box.height.toFloat()

    // The renderer's own editor math resolves a LaTeX offset to the row it really
    // sits in: a fraction's numerator and denominator are different rows, and a
    // power's exponent sits above its base. Falls back to box interpolation only
    // when the library cannot place the offset.
    fun precise(latexOffset: Int): MathCursorStop? {
        val pos = runCatching {
            CursorCalculator.calculate(latexOffset, layout.map, layout.padX, layout.padY)
        }.getOrNull() ?: return null
        return MathCursorStop(-1, pos.x, pos.y, pos.y + pos.height)
    }

    fun matchingNode(start: Int, end: Int): MathCursorNodeBox? {
        val exact = nodes.filter { it.sourceStart <= start && it.sourceEnd >= end }
        return (exact.ifEmpty { nodes.filter { it.sourceEnd > start && it.sourceStart < end } })
            .minWithOrNull(compareBy<MathCursorNodeBox> { it.sourceEnd - it.sourceStart }.thenBy { it.width * it.height })
    }

    fun position(node: MathCursorNodeBox, fraction: Float): MathCursorStop = MathCursorStop(
        offset = -1,
        x = (node.x + node.width * fraction).coerceIn(0f, formulaWidth),
        top = node.y,
        bottom = node.y + node.height,
    )

    /** The native renderer exposes an indexed root as one box; restore its two caret rows. */
    fun rootRowStop(latexOffset: Int, anchor: LatexStructureAnchor, index: Boolean): MathCursorStop? {
        val native = precise(latexOffset) ?: return null
        val rootBox = matchingNode(anchor.latexStart, anchor.latexEnd) ?: return native
        val x = if (index) {
            val indexLayout = rootIndexLayouts[anchor] ?: return native
            val localOffset = (latexOffset - anchor.innerStart).coerceIn(0, anchor.innerEnd - anchor.innerStart)
            val localX = runCatching {
                CursorCalculator.calculate(localOffset, indexLayout.map, indexLayout.padX, indexLayout.padY)?.x
            }.getOrNull() ?: return native
            // The renderer reports one box for the entire radical, so position the index
            // relative to its measured small formula and anchor its right edge after the
            // index placeholder, before the radical begins to rise.
            val indexRight = rootBox.x + rootBox.height * 0.49f
            (indexRight - indexLayout.box.width.toFloat() + localX).coerceIn(0f, formulaWidth)
        } else native.x
        if (index) {
            val indexLayout = rootIndexLayouts[anchor] ?: return native
            val split = rootBox.y + rootBox.height * 0.36f
            return native.copy(x = x, top = rootBox.y, bottom = split)
        }

        val radicandLayout = rootRadicandLayouts[anchor] ?: return native
        val localOffset = (latexOffset - anchor.radicandLatexStart)
            .coerceIn(0, anchor.radicandLatexEnd - anchor.radicandLatexStart)
        val local = runCatching {
            CursorCalculator.calculate(localOffset, radicandLayout.map, radicandLayout.padX, radicandLayout.padY)
        }.getOrNull() ?: return native
        // The outer layout collapses the whole radical to one node. Reuse the cursor library's
        // exact inner radicand row, aligned to the bottom of that node (the radical's baseline).
        val radicandTop = rootBox.y + rootBox.height - radicandLayout.box.height.toFloat()
        return native.copy(
            x = x,
            top = radicandTop + local.y,
            bottom = radicandTop + local.y + local.height,
        )
    }

    fun rootPart(span: LatexSourceSpan): Pair<LatexStructureAnchor, Boolean>? = serialized.anchors
        .asSequence()
        .filter { it.kind == LatexStructureAnchor.Kind.ROOT }
        .mapNotNull { anchor ->
            val isIndex = anchor.innerStart >= 0 &&
                span.sourceStart >= anchor.numStart && span.sourceEnd <= anchor.numEnd &&
                span.latexStart >= anchor.innerStart && span.latexEnd <= anchor.innerEnd
            val isRadicand = anchor.radicandLatexStart >= 0 &&
                span.sourceStart >= anchor.denStart && span.sourceEnd <= anchor.denEnd &&
                span.latexStart >= anchor.radicandLatexStart && span.latexEnd <= anchor.radicandLatexEnd
            when {
                isIndex -> anchor to true
                isRadicand -> anchor to false
                else -> null
            }
        }
        .minByOrNull { it.first.latexEnd - it.first.latexStart }

    /** A stop at [latexOffset], or the interpolated node box when the library declines. */
    fun stopAt(offset: Int, latexOffset: Int, nodeStart: Int, nodeEnd: Int): MathCursorStop {
        precise(latexOffset)?.let { return it }
        val node = matchingNode(nodeStart, nodeEnd) ?: return MathCursorStop(offset, 0f, 0f, 0f)
        val local = if (node.sourceEnd > node.sourceStart) {
            ((latexOffset - node.sourceStart) / (node.sourceEnd - node.sourceStart).toFloat()).coerceIn(0f, 1f)
        } else 0f
        return position(node, local)
    }

    val mapped = mutableMapOf<Int, MutableList<MathCursorStop>>()
    for (span in serialized.spans) {
        val texLength = (span.latexEnd - span.latexStart).coerceAtLeast(1)
        val sourceLength = span.sourceEnd - span.sourceStart
        val rootPart = rootPart(span)
        for (offset in cursorOffsets) {
            if (sourceLength == 0 && offset == span.sourceStart) {
                // An empty slot renders as one box (\square). Put the caret just after
                // the box so it stays visible and the next key fills the slot naturally.
                // Indexed-root arguments are a special case: the native cursor map treats
                // the whole \sqrt[...]{} as one node. Its index slot begins at latexStart;
                // the usual latexEnd would jump across to the radicand.
                val latexOffset = span.latexEnd
                val stop = rootPart?.let { (anchor, index) -> rootRowStop(latexOffset, anchor, index) }
                    ?: stopAt(offset, latexOffset, span.latexStart, span.latexEnd)
                mapped.getOrPut(offset) { mutableListOf() } += stop
            } else if (sourceLength > 0 && offset in span.sourceStart..span.sourceEnd) {
                val sourceFraction = (offset - span.sourceStart).toFloat() / sourceLength
                val latexOffset = (span.latexStart + sourceFraction * texLength)
                    .toInt().coerceIn(span.latexStart, span.latexEnd)
                val stop = rootPart?.let { (anchor, index) -> rootRowStop(latexOffset, anchor, index) }
                    ?: stopAt(offset, latexOffset, span.latexStart, span.latexEnd)
                mapped.getOrPut(offset) { mutableListOf() } += stop
            }
        }
    }

    for (anchor in serialized.anchors) {
        if (anchor.offset !in cursorOffsets) continue
        if (anchor.kind == LatexStructureAnchor.Kind.TRAILING) {
            // Fractions and roots hide structural punctuation in the rendered formula.
            // This anchor places the source position after the structure on the baseline.
            val following = serialized.spans.firstOrNull {
                it.sourceStart == anchor.offset && it.sourceEnd > anchor.offset
            }
            val followingStop = following?.let { precise(it.latexStart) }
            // Ask the renderer for the position after the LaTeX structure. This preserves
            // the local row when a root/fraction sits inside a numerator, denominator,
            // exponent, or another root; a global baseline would jump out of that slot.
            val structureEnd = precise(anchor.latexEnd)
            val glyphHeight = nodes.asSequence()
                .filter { it.sourceEnd > it.sourceStart && it.sourceEnd - it.sourceStart <= 2 && it.height > 0f }
                .map { it.height }
                .filter { it < formulaHeight * 0.6f }
                .maxOrNull()
                ?: formulaHeight * 0.36f
            val baseline = layout.box.ascent.toFloat()
            val x = followingStop?.x ?: structureEnd?.x ?: formulaWidth
            val top = followingStop?.top ?: structureEnd?.top ?: (baseline - glyphHeight * 0.82f)
            val bottom = followingStop?.bottom ?: structureEnd?.bottom ?: (baseline + glyphHeight * 0.18f)
            val point = MathCursorStop(
                anchor.offset,
                x.coerceIn(0f, formulaWidth),
                top.coerceIn(0f, formulaHeight),
                bottom.coerceIn(0f, formulaHeight),
            )
            mapped[anchor.offset] = mutableListOf(point)
            continue
        }
        // A glyph span already owns this offset (e.g. "/" is also the numerator's
        // last character); blending two positions would park the caret between rows.
        if (anchor.offset in mapped) continue
        when (anchor.kind) {
            LatexStructureAnchor.Kind.TRAILING -> Unit
            LatexStructureAnchor.Kind.FRACTION -> {
                // The separator has no glyph; park a compact caret on the bar, which
                // the renderer splits at the vertical midpoint of the fraction node.
                // A fraction inside a radical has no child boxes in the outer layout. Use the
                // separately measured radicand to put its separator on its own fraction bar.
                val root = serialized.anchors.asSequence()
                    .filter { it.kind == LatexStructureAnchor.Kind.ROOT }
                    .filter { anchor.numStart >= it.denStart && anchor.denEnd <= it.denEnd }
                    .minByOrNull { it.latexEnd - it.latexStart }
                val radicand = root?.let { rootRadicandLayouts[it] }
                val rootNode = root?.let { matchingNode(it.latexStart, it.latexEnd) }
                val localNode = if (root != null && radicand != null) {
                    val start = anchor.latexStart - root.radicandLatexStart
                    val end = anchor.latexEnd - root.radicandLatexStart
                    radicand.nodes.asSequence()
                        .filter { it.sourceStart <= start && it.sourceEnd >= end }
                        .minByOrNull { it.sourceEnd - it.sourceStart }
                } else null
                if (root != null && radicand != null && rootNode != null && localNode != null) {
                    val localOrigin = CursorCalculator.calculate(0, radicand.map, radicand.padX, radicand.padY)
                    val rootOrigin = precise(root.radicandLatexStart)
                    val originX = if (localOrigin != null && rootOrigin != null) rootOrigin.x - localOrigin.x
                    else rootNode.x + rootNode.height * 0.43f - localNode.x
                    val originY = rootNode.y + rootNode.height - radicand.box.height.toFloat()
                    val barY = originY + localNode.y + localNode.height * 0.5f
                    val halfHeight = localNode.height * 0.16f
                    mapped.getOrPut(anchor.offset) { mutableListOf() } += MathCursorStop(
                        -1,
                        (originX + localNode.x + localNode.width * 0.5f).coerceIn(0f, formulaWidth),
                        (barY - halfHeight).coerceIn(0f, formulaHeight),
                        (barY + halfHeight).coerceIn(0f, formulaHeight),
                    )
                } else {
                    val node = matchingNode(anchor.latexStart, anchor.latexEnd) ?: continue
                    val barY = node.y + node.height * 0.5f
                    val halfHeight = node.height * 0.16f
                    mapped.getOrPut(anchor.offset) { mutableListOf() } += MathCursorStop(
                        -1,
                        (node.x + node.width * 0.5f).coerceIn(0f, formulaWidth),
                        (barY - halfHeight).coerceIn(0f, formulaHeight),
                        (barY + halfHeight).coerceIn(0f, formulaHeight),
                    )
                }
            }
            LatexStructureAnchor.Kind.ROOT -> {
                val point = stopAt(anchor.offset, anchor.latexStart, anchor.latexStart, anchor.latexEnd)
                mapped.getOrPut(anchor.offset) { mutableListOf() } += point
            }
        }
    }

    val resolved = cursorOffsets.distinct().mapNotNull { offset ->
        val points = mapped[offset].orEmpty()
        if (points.isEmpty()) return@mapNotNull null
        // Adjacent source tokens share a boundary. Averaging their edges keeps the caret centered
        // in the tiny spacing LaTeX inserts between operators and function names.
        MathCursorStop(
            offset,
            points.map { it.x }.average().toFloat(),
            points.map { it.top }.average().toFloat(),
            points.map { it.bottom }.average().toFloat(),
        )
    }

    // Fraction interiors can lose their row information in the cursor map (nested \frac,
    // placeholders inside \frac, deep groups): an interior offset's stop then spans the
    // whole fraction and its caret crosses the bar. Snap any such stop onto its row —
    // numerator above the fraction's midline, denominator below.
    val fracAnchors = serialized.anchors
        .filter { it.kind == LatexStructureAnchor.Kind.FRACTION && it.numStart >= 0 }
    val rowSnapped = if (fracAnchors.isEmpty()) resolved else resolved.map { stop ->
        val anchor = fracAnchors
            .filter { stop.offset in it.numStart..it.numEnd || stop.offset in it.denStart..it.denEnd }
            .minByOrNull { it.latexEnd - it.latexStart }
            ?: return@map stop
        val inside = resolved.filter { it.offset in anchor.numStart..anchor.denEnd }
        if (inside.size < 2) return@map stop
        val top = inside.minOf { it.top }
        val bottom = inside.maxOf { it.bottom }
        val mid = (top + bottom) / 2f
        val inNumerator = stop.offset in anchor.numStart..anchor.numEnd
        val center = (stop.top + stop.bottom) / 2f
        val spansMid = stop.top < mid - 1f && stop.bottom > mid + 1f
        val wrongSide = if (inNumerator) center > mid else center < mid
        if (!spansMid && !wrongSide) return@map stop
        val rowCenter = if (inNumerator) top + (mid - top) * 0.5f
        else mid + (bottom - mid) * 0.5f
        val rowHeight = minOf(stop.bottom - stop.top, (bottom - top) * 0.42f)
        stop.copy(top = rowCenter - rowHeight / 2f, bottom = rowCenter + rowHeight / 2f)
    }

    // Stops at the edges of tall constructs (\sqrt, \left( … \right)) inherit the whole
    // construct's height, so their caret floats mid-structure instead of on the baseline
    // where the next input actually lands. Re-seat any stop spanning nearly the full
    // formula height onto the baseline row.
    val extentTop = rowSnapped.minOf { it.top }
    val extentBottom = rowSnapped.maxOf { it.bottom }
    val extent = extentBottom - extentTop
    if (extent <= 0f) return rowSnapped
    val heights = rowSnapped.map { it.bottom - it.top }
        .filter { it < extent * 0.75f }.sorted()
    val rowHeight = if (heights.isEmpty()) extent * 0.4f else heights[heights.size / 2]
    val baseline = layout.box.ascent.toFloat()
        .coerceIn(extentTop + rowHeight / 2f, extentBottom - rowHeight / 2f)
    return rowSnapped.map { stop ->
        if (stop.bottom - stop.top > extent * 0.8f) {
            stop.copy(top = baseline - rowHeight / 2f, bottom = baseline + rowHeight / 2f)
        } else stop
    }
}

/** Cursor stops follow rendered math parts, skipping hidden parser punctuation such as `sqrt(`. */
internal fun mathCursorStops(source: String): List<Int> =
    MathVisualParser(source).parse().cursorStops().distinct().sorted()

/**
 * Whether typing at [end] lands inside an unclosed slot of this node — an empty
 * placeholder or the interior of an unclosed group/call — so the caret belongs to
 * the inner row rather than to the position after the whole construct.
 */
private fun MathVisualNode.openAt(end: Int): Boolean = when (this) {
    is MathGlyph -> false
    is MathPlaceholder -> offset == end
    is MathSequence -> parts.any { it.openAt(end) }
    is MathFraction -> numerator.openAt(end) || denominator.openAt(end)
    is MathPower -> base.openAt(end) || exponent.openAt(end)
    is MathRoot -> index.openAt(end) || radicand.openAt(end)
    is MathGroup -> child.openAt(end) || (closing == null && end in (start + 1)..this.end)
    is MathCall -> arguments.any { it.openAt(end) } || (closing == null && end in (opening + 1)..this.end)
}

/**
 * Ranges (start until end) of fraction denominators that are not already parenthesized.
 * Used to detect when the caret is editing inside a bare denominator like the `5` in `1/5`,
 * so a typed factor can be wrapped in as `1/(5x)` instead of escaping to `(1/5)x`.
 */
internal fun mathBareDenominatorRanges(source: String): List<IntRange> {
    val out = mutableListOf<IntRange>()
    fun walk(node: MathVisualNode) {
        when (node) {
            is MathFraction -> {
                if (node.denominator !is MathGroup && node.denominator.end > node.denominator.start) {
                    out += node.denominator.start until node.denominator.end
                }
                walk(node.numerator)
                walk(node.denominator)
            }
            is MathSequence -> node.parts.forEach(::walk)
            is MathPower -> { walk(node.base); walk(node.exponent) }
            is MathRoot -> { walk(node.index); walk(node.radicand) }
            is MathGroup -> walk(node.child)
            is MathCall -> node.arguments.forEach(::walk)
            else -> {}
        }
    }
    walk(MathVisualParser(source).parse())
    return out
}

internal fun mathHasOpenSlots(source: String): Boolean =
    MathVisualParser(source).parse().placeholderOffsets().isNotEmpty()

/** Render the calculator's small expression grammar in MathLive's native editor. */
internal fun mathSourceToLatex(source: String): String =
    MathVisualParser(source).parse().toLatexSource().latex

/** Match the native LaTeX renderer's point size to a Compose sp size on this display. */
internal fun mathPreviewSizePt(fontSize: TextUnit, density: androidx.compose.ui.unit.Density): Double =
    with(density) { fontSize.toPx().toDouble() / AndroidText.POINTS_TO_PX }

private sealed interface MathVisualNode { val start: Int; val end: Int }
private data class MathGlyph(val text: String, override val start: Int, override val end: Int, val italic: Boolean = false) : MathVisualNode
private data class MathSequence(val parts: List<MathVisualNode>, override val start: Int, override val end: Int) : MathVisualNode
private data class MathFraction(val numerator: MathVisualNode, val denominator: MathVisualNode, val separator: Int, override val start: Int, override val end: Int) : MathVisualNode
private data class MathPower(val base: MathVisualNode, val exponent: MathVisualNode, override val start: Int, override val end: Int) : MathVisualNode
private data class MathRoot(
    val index: MathVisualNode,
    val radicand: MathVisualNode,
    val indexed: Boolean,
    override val start: Int,
    override val end: Int,
) : MathVisualNode
private data class MathGroup(val child: MathVisualNode, val closing: Int?, override val start: Int, override val end: Int) : MathVisualNode
private data class MathCall(
    val name: String,
    val nameStart: Int,
    val nameEnd: Int,
    val opening: Int,
    val closing: Int?,
    val separators: List<Int>,
    val arguments: List<MathVisualNode>,
    override val start: Int,
    override val end: Int,
) : MathVisualNode
private data class MathPlaceholder(val offset: Int) : MathVisualNode { override val start get() = offset; override val end get() = offset }

@Composable
private fun MathVisual(
    node: MathVisualNode,
    cursor: Int,
    sourceLength: Int,
    onCursorMove: (Int) -> Unit,
    slotOffsets: Set<Int>,
    size: TextUnit,
    color: Color,
) {
    when (node) {
        is MathGlyph -> Row(verticalAlignment = Alignment.CenterVertically) {
            val sourceSpan = node.end - node.start
            if (sourceSpan == node.text.length && sourceSpan > 1) {
                node.text.forEachIndexed { index, char ->
                    if (cursor == node.start + index && cursor !in slotOffsets) MathCaret(size, color)
                    Text(
                        char.toString(), color = color, fontSize = size,
                        fontStyle = if (node.italic) FontStyle.Italic else FontStyle.Normal,
                        maxLines = 1,
                        modifier = Modifier.pointerInput(node.start, index) {
                            detectTapGestures { point ->
                                val after = point.x >= this.size.width / 2f
                                onCursorMove(node.start + index + if (after) 1 else 0)
                            }
                        },
                    )
                }
            } else {
                if (cursor == node.start && cursor !in slotOffsets) MathCaret(size, color)
                Text(
                    node.text,
                    color = color,
                    fontSize = size,
                    fontStyle = if (node.italic) FontStyle.Italic else FontStyle.Normal,
                    maxLines = 1,
                    modifier = Modifier.pointerInput(node.start, node.end) {
                        detectTapGestures { point ->
                            val fraction = (point.x / this.size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val span = node.end - node.start
                            onCursorMove(if (fraction < 0.5f) node.start else node.start + span)
                        }
                    },
                )
            }
        }
        is MathSequence -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            node.parts.forEach { MathVisual(it, cursor, sourceLength, onCursorMove, slotOffsets, size, color) }
        }
        is MathFraction -> Column(
            modifier = Modifier.width(IntrinsicSize.Max).padding(horizontal = 3.dp, vertical = 1.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            MathVisual(node.numerator.withoutGroup(), cursor, sourceLength, onCursorMove, slotOffsets, size * 0.78f, color)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().pointerInput(node.separator) {
                detectTapGestures { onCursorMove(node.separator) }
            }) {
                if (cursor == node.separator) MathCaret(size * 0.65f, color)
                Spacer(Modifier.weight(1f).height(1.dp).background(color.copy(alpha = 0.78f)))
            }
            MathVisual(node.denominator.withoutGroup(), cursor, sourceLength, onCursorMove, slotOffsets, size * 0.78f, color)
        }
        is MathPower -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            MathVisual(node.base, cursor, sourceLength, onCursorMove, slotOffsets, size, color)
            if (cursor == node.base.end && cursor !in slotOffsets) MathCaret(size * 0.62f, color)
            Box(Modifier.offset(y = (-6).dp)) {
                MathVisual(node.exponent.withoutGroup(), cursor, sourceLength, onCursorMove, slotOffsets, size * 0.62f, color)
            }
        }
        is MathRoot -> {
            if (cursor == node.start && cursor !in slotOffsets) MathCaret(size, color)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                Box {
                    Text(
                        "√",
                        color = color,
                        fontSize = size * 1.35f,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp).pointerInput(node.start) { detectTapGestures { onCursorMove(node.radicand.start) } },
                    )
                    if (node.indexed) {
                        Box(Modifier.offset(x = (-1).dp, y = (-2).dp)) {
                            MathVisual(node.index.withoutGroup(), cursor, sourceLength, onCursorMove, slotOffsets, size * 0.5f, color)
                        }
                    }
                }
                Column(
                    modifier = Modifier.width(IntrinsicSize.Max).padding(top = 2.dp),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(color.copy(alpha = 0.78f)))
                    MathVisual(node.radicand.withoutGroup(), cursor, sourceLength, onCursorMove, slotOffsets, size, color)
                }
                if (cursor == node.end && cursor !in slotOffsets) MathCaret(size, color)
            }
        }
        is MathGroup -> Row(verticalAlignment = Alignment.CenterVertically) {
            MathVisual(MathGlyph("(", node.start, node.start + 1), cursor, sourceLength, onCursorMove, slotOffsets, size, color)
            MathVisual(node.child, cursor, sourceLength, onCursorMove, slotOffsets, size, color)
            node.closing?.let { MathVisual(MathGlyph(")", it, it + 1), cursor, sourceLength, onCursorMove, slotOffsets, size, color) }
        }
        is MathCall -> Row(verticalAlignment = Alignment.CenterVertically) {
            MathVisual(MathGlyph(node.name, node.nameStart, node.nameEnd), cursor, sourceLength, onCursorMove, slotOffsets, size * 0.86f, color)
            MathVisual(MathGlyph("(", node.opening, node.opening + 1), cursor, sourceLength, onCursorMove, slotOffsets, size, color)
            node.arguments.forEachIndexed { index, argument ->
                if (index > 0) {
                    val separator = node.separators.getOrElse(index - 1) { argument.start }
                    MathVisual(MathGlyph(",", separator, separator + 1), cursor, sourceLength, onCursorMove, slotOffsets, size * 0.8f, color)
                }
                MathVisual(argument, cursor, sourceLength, onCursorMove, slotOffsets, size, color)
            }
            node.closing?.let { MathVisual(MathGlyph(")", it, it + 1), cursor, sourceLength, onCursorMove, slotOffsets, size, color) }
        }
        is MathPlaceholder -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.pointerInput(node.offset) {
            detectTapGestures { onCursorMove(node.offset) }
        }) {
            Text("□", color = color.copy(alpha = 0.42f), fontSize = size, maxLines = 1)
            if (cursor == node.offset) {
                Spacer(Modifier.width(2.dp))
                MathCaret(size, color)
            }
        }
    }
}

@Composable
private fun MathCaret(size: TextUnit, color: Color) {
    Spacer(Modifier.width(1.5.dp).height(size.value.dp * 1.25f).background(LocalPalette.current.accent.toComposeColor()))
}

private fun MathVisualNode.withoutGroup(): MathVisualNode = (this as? MathGroup)?.child ?: this

private fun MathVisualNode.isOperatorGlyph(): Boolean =
    this is MathGlyph && text in setOf("+", "-", "×", "÷", "=", "<", ">")

private fun MathVisualNode.endsInFraction(): Boolean = when (this) {
    is MathFraction -> true
    is MathSequence -> parts.lastOrNull()?.endsInFraction() == true
    else -> false
}

/** Convert the calculator grammar to LaTeX while retaining source-to-rendered cursor mappings. */
private fun MathVisualNode.toLatexSource(): MathLatexSource =
    MathLatexBuilder().apply { append(this@toLatexSource) }.build()

private class MathLatexBuilder {
    private val output = StringBuilder()
    private val spans = mutableListOf<LatexSourceSpan>()
    private val anchors = mutableListOf<LatexStructureAnchor>()

    fun build() = MathLatexSource(output.toString(), spans.toList(), anchors.toList())

    private fun appendMapped(value: String, sourceStart: Int, sourceEnd: Int) {
        val start = output.length
        output.append(value)
        if (value.isNotEmpty()) spans += LatexSourceSpan(start, output.length, sourceStart, sourceEnd)
    }

    fun append(node: MathVisualNode) {
        when (node) {
            is MathGlyph -> appendMapped(
                when (node.text) {
                    "×" -> "\\cdot "
                    "π" -> "\\pi "
                    "τ" -> "\\tau "
                    "Ans" -> "\\mathrm{Ans}"
                    "%" -> "\\%"
                    else -> node.text
                },
                node.start,
                node.end,
            )
            is MathPlaceholder -> appendMapped("\\square", node.offset, node.offset)
            is MathSequence -> {
                // The LaTeX engine drops an atom sitting directly against a fraction's closing
                // brace (\frac{1}{5}x loses the x), so implicit products get a thin space.
                var afterFraction = false
                node.parts.forEach { part ->
                    if (afterFraction && !part.isOperatorGlyph()) output.append("\\,")
                    append(part)
                    afterFraction = part.endsInFraction()
                }
            }
            is MathFraction -> {
                val start = output.length
                output.append("\\frac{")
                append(node.numerator.withoutGroup())
                val innerEnd = output.length
                output.append("}{")
                val innerStart = output.length
                append(node.denominator.withoutGroup())
                output.append('}')
                anchors += LatexStructureAnchor(
                    node.separator, start, output.length, LatexStructureAnchor.Kind.FRACTION,
                    innerEnd = innerEnd, innerStart = innerStart,
                    numStart = node.numerator.start, numEnd = node.numerator.end,
                    denStart = node.denominator.start, denEnd = node.denominator.end,
                )
                // The slot just past the fraction sits on the baseline: typing there continues
                // the outer expression, unlike the denominator row which edits underneath.
                // Skip it while the denominator is still open (empty placeholder, unclosed
                // group or exponent) — the caret then belongs to the inner row. This applies
                // even at the end of the input: the caret after a finished fraction is outside.
                if (!node.denominator.openAt(node.end)) {
                    anchors += LatexStructureAnchor(
                        node.end, output.length, output.length, LatexStructureAnchor.Kind.TRAILING,
                    )
                }
            }
            is MathPower -> {
                output.append('{')
                append(node.base)
                output.append("}^{")
                append(node.exponent.withoutGroup())
                output.append('}')
            }
            is MathRoot -> {
                val start = output.length
                var indexLatexStart = -1
                var indexLatexEnd = -1
                val index = node.index.withoutGroup()
                val radicand = node.radicand.withoutGroup()
                if (node.indexed) {
                    output.append("\\sqrt[")
                    indexLatexStart = output.length
                    append(index)
                    indexLatexEnd = output.length
                    output.append("]{")
                } else output.append("\\sqrt{")
                val radicandLatexStart = output.length
                append(radicand)
                val radicandLatexEnd = output.length
                output.append('}')
                anchors += LatexStructureAnchor(
                    node.start, start, output.length, LatexStructureAnchor.Kind.ROOT,
                    innerStart = indexLatexStart,
                    innerEnd = indexLatexEnd,
                    numStart = if (node.indexed) index.start else -1,
                    numEnd = if (node.indexed) index.end else -1,
                    denStart = radicand.start,
                    denEnd = radicand.end,
                    radicandLatexStart = radicandLatexStart,
                    radicandLatexEnd = radicandLatexEnd,
                )
                // The source's closing `)` is hidden in the typeset formula. Give its
                // post-root offset a real baseline stop; otherwise → changes the source
                // offset but the caret falls back to the radicand's last visible position.
                // A closed root has a distinct source position after its hidden `)` even while
                // its slots are empty. Keep that stop available so → can leave an empty root.
                // An incomplete root has no such boundary: its end is still the radicand's end,
                // where typing must continue under the radical.
                if (node.end > radicand.end) {
                    anchors += LatexStructureAnchor(
                        node.end, output.length, output.length, LatexStructureAnchor.Kind.TRAILING,
                    )
                }
            }
            is MathGroup -> {
                if (node.closing == null) {
                    // Unclosed group: show an honestly open paren, not a fake \right).
                    appendMapped("(", node.start, node.start + 1)
                    append(node.child)
                } else {
                    appendMapped("\\left(", node.start, node.start + 1)
                    append(node.child)
                    appendMapped("\\right)", node.closing, node.closing + 1)
                }
            }
            is MathCall -> appendCall(node)
        }
    }

    private fun appendCall(node: MathCall) {
        if (node.name == "abs") {
            val start = output.length
            output.append("\\left|")
            spans += LatexSourceSpan(start, output.length, node.nameStart, node.nameEnd)
            spans += LatexSourceSpan(start, output.length, node.opening, node.opening + 1)
            node.arguments.firstOrNull()?.let(::append)
            node.closing?.let { appendMapped("\\right|", it, it + 1) } ?: output.append("\\right|")
            return
        }
        val command = when (node.name) {
            "sin", "cos", "tan", "sinh", "cosh", "tanh", "ln", "log", "exp" -> "\\${node.name}"
            "asin", "arcsin" -> "\\arcsin"
            "acos", "arccos" -> "\\arccos"
            "atan", "arctan" -> "\\arctan"
            "log2" -> "\\log_2"
            else -> "\\operatorname{${node.name}}"
        }
        appendMapped(command, node.nameStart, node.nameEnd)
        output.append("\\,")
        appendMapped("\\left(", node.opening, node.opening + 1)
        node.arguments.forEachIndexed { index, argument ->
            if (index > 0) {
                val comma = node.separators.getOrElse(index - 1) { argument.start }
                appendMapped(",\\,", comma, comma + 1)
            }
            append(argument)
        }
        node.closing?.let { appendMapped("\\right)", it, it + 1) } ?: output.append("\\right)")
    }
}

private fun MathVisualNode.placeholderOffsets(): Set<Int> = when (this) {
    is MathPlaceholder -> setOf(offset)
    is MathSequence -> parts.flatMapTo(mutableSetOf()) { it.placeholderOffsets() }
    is MathFraction -> numerator.placeholderOffsets() + denominator.placeholderOffsets()
    is MathPower -> base.placeholderOffsets() + exponent.placeholderOffsets()
    is MathRoot -> index.placeholderOffsets() + radicand.placeholderOffsets()
    is MathGroup -> child.placeholderOffsets()
    is MathCall -> arguments.flatMapTo(mutableSetOf()) { it.placeholderOffsets() }
    is MathGlyph -> emptySet()
}

private fun MathVisualNode.cursorStops(): List<Int> = when (this) {
    is MathGlyph -> if (end - start == text.length) (start..end).toList() else listOf(start, end)
    is MathPlaceholder -> listOf(offset)
    is MathSequence -> parts.flatMap { it.cursorStops() }
    is MathFraction -> numerator.withoutGroup().cursorStops() + separator + denominator.withoutGroup().cursorStops() + end
    is MathPower -> base.cursorStops() + base.end + exponent.withoutGroup().cursorStops() + end
    is MathRoot -> listOf(start) + index.withoutGroup().cursorStops() + radicand.withoutGroup().cursorStops() + end
    is MathGroup -> listOf(start, start + 1) + child.cursorStops() + listOfNotNull(closing, closing?.plus(1))
    is MathCall -> listOf(nameStart, nameEnd, opening, opening + 1) + separators + arguments.flatMap { it.cursorStops() } + listOfNotNull(closing, closing?.plus(1)) + end
}

/**
 * The renderer can give both rows of a root the same caret baseline. Keep structural up/down
 * navigation available as a fallback between fraction rows, powers, and indexed roots.
 */
internal fun mathVerticalTargetRange(source: String, offset: Int, up: Boolean): IntRange? {
    data class Candidate(val size: Int, val target: IntRange)
    val candidates = mutableListOf<Candidate>()
    fun range(node: MathVisualNode) = node.start..node.end

    fun visit(node: MathVisualNode) {
        when (node) {
            is MathFraction -> {
                val numerator = range(node.numerator.withoutGroup())
                val denominator = range(node.denominator.withoutGroup())
                if (up && offset in denominator) candidates += Candidate(node.end - node.start, numerator)
                else if (!up && offset in numerator) candidates += Candidate(node.end - node.start, denominator)
                visit(node.numerator)
                visit(node.denominator)
            }
            is MathPower -> {
                val base = range(node.base)
                val exponent = range(node.exponent.withoutGroup())
                if (up && offset in base) candidates += Candidate(node.end - node.start, exponent)
                else if (!up && offset in exponent) candidates += Candidate(node.end - node.start, base)
                visit(node.base)
                visit(node.exponent)
            }
            is MathRoot -> {
                val index = range(node.index.withoutGroup())
                val radicand = range(node.radicand.withoutGroup())
                if (node.indexed && up && offset in radicand) candidates += Candidate(node.end - node.start, index)
                else if (node.indexed && !up && offset in index) candidates += Candidate(node.end - node.start, radicand)
                visit(node.index)
                visit(node.radicand)
            }
            is MathSequence -> node.parts.forEach(::visit)
            is MathGroup -> visit(node.child)
            is MathCall -> node.arguments.forEach(::visit)
            is MathGlyph, is MathPlaceholder -> Unit
        }
    }

    visit(MathVisualParser(source).parse())
    return candidates.minByOrNull { it.size }?.target
}

/** Parses enough of the calculator grammar to typeset incomplete expressions as the user edits. */
private class MathVisualParser(private val source: String) {
    private enum class Kind { NUMBER, NAME, OP, LEFT, RIGHT, COMMA, OTHER, END }
    private data class Token(val kind: Kind, val text: String, val start: Int, val end: Int)

    private val tokens = tokenize(source)
    private var position = 0
    private val current: Token get() = tokens[position]

    fun parse(): MathVisualNode {
        if (source.isBlank()) return MathPlaceholder(0)
        return runCatching {
            val parsed = expression()
            if (current.kind == Kind.END) parsed else MathGlyph(source, 0, source.length)
        }.getOrElse { MathGlyph(source, 0, source.length) }
    }

    private fun expression(): MathVisualNode {
        val parts = mutableListOf<MathVisualNode>()
        parts += product()
        while (current.kind == Kind.OP && (current.text == "+" || current.text == "-")) {
            val op = take()
            parts += MathGlyph(op.text, op.start, op.end)
            parts += if (isTerminator()) MathPlaceholder(current.start) else product()
        }
        return sequence(parts)
    }

    private fun product(): MathVisualNode {
        var result = unary()
        while (true) {
            when {
                current.kind == Kind.OP && current.text == "/" -> {
                    val division = take()
                    val denominator = if (isTerminator()) MathPlaceholder(division.end) else unary()
                    result = MathFraction(result, denominator, division.start, result.start, denominator.end)
                }
                current.kind == Kind.OP && current.text == "*" -> {
                    val op = take()
                    val next = if (isTerminator()) MathPlaceholder(op.end) else unary()
                    result = MathSequence(listOf(result, MathGlyph("×", op.start, op.end), next), result.start, next.end)
                }
                startsPrimary(current) -> {
                    val next = unary()
                    result = MathSequence(listOf(result, next), result.start, next.end)
                }
                else -> return result
            }
        }
    }

    private fun unary(): MathVisualNode {
        if (current.kind == Kind.OP && (current.text == "+" || current.text == "-")) {
            val sign = take()
            val next = if (isTerminator()) MathPlaceholder(sign.end) else unary()
            return MathSequence(listOf(MathGlyph(sign.text, sign.start, sign.end), next), sign.start, next.end)
        }
        var result = power()
        while (current.kind == Kind.OP && (current.text == "!" || current.text == "%")) {
            val op = take()
            result = MathSequence(listOf(result, MathGlyph(op.text, op.start, op.end)), result.start, op.end)
        }
        return result
    }

    private fun power(): MathVisualNode {
        var result = primary()
        if (current.kind == Kind.OP && current.text == "^") {
            take()
            val exponent = if (isTerminator()) MathPlaceholder(current.start) else unary()
            result = MathPower(result, exponent, result.start, exponent.end)
        }
        return result
    }

    private fun primary(): MathVisualNode {
        val token = current
        if (token.kind == Kind.END || token.kind == Kind.RIGHT || token.kind == Kind.COMMA) return MathPlaceholder(token.start)
        take()
        return when (token.kind) {
            Kind.NUMBER -> MathGlyph(token.text, token.start, token.end)
            Kind.NAME -> named(token)
            Kind.LEFT -> {
                val child = if (current.kind == Kind.RIGHT) MathPlaceholder(token.end) else expression()
                val close = if (current.kind == Kind.RIGHT) take() else null
                MathGroup(child, close?.start, token.start, close?.end ?: child.end)
            }
            Kind.OTHER, Kind.OP -> MathGlyph(token.text, token.start, token.end)
            else -> MathPlaceholder(token.start)
        }
    }

    private fun named(token: Token): MathVisualNode {
        val rawName = token.text
        val name = rawName.lowercase()
        if (current.kind != Kind.LEFT || name in setOf("pi", "π", "tau", "e", "x", "ans")) return when (name) {
            "pi", "π" -> MathGlyph("π", token.start, token.end, italic = true)
            "tau" -> MathGlyph("τ", token.start, token.end, italic = true)
            "x" -> MathGlyph("x", token.start, token.end, italic = true)
            "ans" -> MathGlyph("Ans", token.start, token.end)
            else -> MathGlyph(rawName, token.start, token.end, italic = rawName.length == 1 && rawName[0].isLetter())
        }
        val left = take()
        val args = mutableListOf<MathVisualNode>()
        val separators = mutableListOf<Int>()
        if (current.kind == Kind.RIGHT) {
            args += MathPlaceholder(left.end)
        } else {
            args += expression()
            while (current.kind == Kind.COMMA) {
                val comma = take()
                separators += comma.start
                args += if (current.kind == Kind.RIGHT || current.kind == Kind.END) MathPlaceholder(comma.end) else expression()
            }
        }
        val close = if (current.kind == Kind.RIGHT) take() else null
        val end = close?.end ?: args.lastOrNull()?.end ?: left.end
        fun argument(index: Int) = args.getOrElse(index) { MathPlaceholder(end - 1) }
        fun genericCall(): MathVisualNode = MathCall(
            name = name,
            nameStart = token.start,
            nameEnd = token.end,
            opening = left.start,
            closing = close?.start,
            separators = separators,
            arguments = args,
            start = token.start,
            end = end,
        )
        return when (name) {
            "sqrt" -> if (args.size == 1) MathRoot(MathGlyph("2", token.start, token.start), argument(0), indexed = false, start = token.start, end = end) else genericCall()
            "root", "nroot" -> if (args.size == 2) MathRoot(argument(0), argument(1), indexed = true, start = token.start, end = end) else genericCall()
            "frac", "fraction" -> if (args.size == 2) MathFraction(argument(0), argument(1), separators.firstOrNull() ?: token.end, token.start, end) else genericCall()
            "pow" -> if (args.size == 2) MathPower(argument(0), argument(1), token.start, end) else genericCall()
            else -> MathCall(name, token.start, token.end, left.start, close?.start, separators, args, token.start, end)
        }
    }

    private fun isTerminator() = current.kind in setOf(Kind.END, Kind.RIGHT, Kind.COMMA)
    private fun startsPrimary(token: Token) = token.kind in setOf(Kind.NUMBER, Kind.NAME, Kind.LEFT)
    private fun take(): Token = tokens[position++]

    private fun sequence(parts: List<MathVisualNode>): MathVisualNode = when (parts.size) {
        0 -> MathPlaceholder(current.start)
        1 -> parts.single()
        else -> MathSequence(parts, parts.first().start, parts.last().end)
    }

    private fun tokenize(text: String): List<Token> {
        val out = mutableListOf<Token>()
        var index = 0
        while (index < text.length) {
            val c = text[index]
            when {
                c.isWhitespace() -> index++
                c.isDigit() || c == '.' -> {
                    val start = index
                    var decimal = c == '.'
                    index++
                    while (index < text.length && (text[index].isDigit() || (text[index] == '.' && !decimal))) {
                        if (text[index] == '.') decimal = true
                        index++
                    }
                    if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                        var end = index + 1
                        if (end < text.length && text[end] in "+-") end++
                        if (end < text.length && text[end].isDigit()) {
                            index = end + 1
                            while (index < text.length && text[index].isDigit()) index++
                        }
                    }
                    out += Token(Kind.NUMBER, text.substring(start, index), start, index)
                }
                c.isLetter() || c == '_' || c == 'π' || c == 'τ' -> {
                    val start = index++
                    while (index < text.length && (text[index].isLetterOrDigit() || text[index] == '_')) index++
                    out += Token(Kind.NAME, text.substring(start, index), start, index)
                }
                c == '(' -> { out += Token(Kind.LEFT, "(", index, index + 1); index++ }
                c == ')' -> { out += Token(Kind.RIGHT, ")", index, index + 1); index++ }
                c == ',' -> { out += Token(Kind.COMMA, ",", index, index + 1); index++ }
                c in "+-−*/×÷^!%" -> {
                    val symbol = when (c) { '−' -> "-"; '×' -> "*"; '÷' -> "/"; else -> c.toString() }
                    out += Token(Kind.OP, symbol, index, index + 1)
                    index++
                }
                else -> { out += Token(Kind.OTHER, c.toString(), index, index + 1); index++ }
            }
        }
        out += Token(Kind.END, "", text.length, text.length)
        return out
    }
}
