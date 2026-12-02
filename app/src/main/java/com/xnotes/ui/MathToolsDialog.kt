package com.xnotes.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.xnotes.core.math.FunctionExpression
import com.xnotes.core.math.findVerticalAsymptotes
import com.xnotes.core.math.LimitApproach
import com.xnotes.core.math.LimitEstimate
import com.xnotes.core.math.LimitKind
import com.xnotes.core.math.estimateLimit
import com.xnotes.core.math.sampleFunction
import com.xnotes.core.model.Rgba
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.math.BigDecimal
import java.math.MathContext
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round

private const val MAX_FUNCTIONS = 5
private const val GRAPH_EXPORT_WIDTH = 720f
private const val GRAPH_EXPORT_HEIGHT = 480f
private const val GRAPH_DEFAULT_X_EXTENT = 10.0

internal enum class MathKeyAction { INSERT, CLEAR, DELETE, EQUALS, ANSWER, FRACTION, POWER, SQUARE, CUBE, SQUARE_ROOT, NTH_ROOT, RECIPROCAL, CURSOR_LEFT, CURSOR_RIGHT, CURSOR_UP, CURSOR_DOWN, NEXT }

internal data class MathKey(val label: String, val token: String = "", val action: MathKeyAction = MathKeyAction.INSERT)

private data class FunctionRow(val id: Int, val expression: String)

private data class ParsedFunction(val label: String, val expression: FunctionExpression, val color: Rgba)

private data class PlotCurve(val label: String, val expression: FunctionExpression, val color: Rgba)

private data class PlotAsymptote(
    val functionLabel: String,
    val x: Double,
    val extendsDown: Boolean,
    val extendsUp: Boolean,
)

private data class FunctionPlot(
    val minX: Double,
    val maxX: Double,
    val minY: Double,
    val maxY: Double,
    val curves: List<PlotCurve>,
    val asymptotes: List<PlotAsymptote>,
)

private data class PlotDomain(val minX: Double, val maxX: Double, val minY: Double, val maxY: Double)

internal data class FunctionValueRow(val x: Double, val value: Double?)

internal fun functionValueRows(
    expression: FunctionExpression,
    centerX: Double,
    step: Double,
    answer: Double = Double.NaN,
): List<FunctionValueRow> {
    if (!centerX.isFinite() || !step.isFinite() || step <= 0.0) return emptyList()
    return (-2..2).map { offset ->
        val x = centerX + offset * step
        val value = runCatching { expression.evaluate(x, answer = answer) }.getOrNull()?.takeUnless { it.isNaN() }
        FunctionValueRow(x, value)
    }
}

/** One aligned keyboard: structural math keys, a number pad, operators, and cursor controls. */
private val calculatorKeys = listOf(
    MathKey("x²", action = MathKeyAction.SQUARE), MathKey("xʸ", action = MathKeyAction.POWER), MathKey("x³", action = MathKeyAction.CUBE),
    MathKey("7", "7"), MathKey("8", "8"), MathKey("9", "9"), MathKey("÷", "/"), MathKey("AC", action = MathKeyAction.CLEAR),
    MathKey("√", action = MathKeyAction.SQUARE_ROOT), MathKey("ⁿ√", action = MathKeyAction.NTH_ROOT), MathKey("a⁄b", action = MathKeyAction.FRACTION),
    MathKey("4", "4"), MathKey("5", "5"), MathKey("6", "6"), MathKey("×", "*"), MathKey("⌫", action = MathKeyAction.DELETE),
    MathKey("sin", "sin("), MathKey("cos", "cos("), MathKey("tan", "tan("),
    MathKey("1", "1"), MathKey("2", "2"), MathKey("3", "3"), MathKey("−", "-"), MathKey("←", action = MathKeyAction.CURSOR_LEFT),
    MathKey("asin", "asin("), MathKey("acos", "acos("), MathKey("atan", "atan("),
    MathKey("0", "0"), MathKey(".", "."), MathKey("Ans", action = MathKeyAction.ANSWER), MathKey("+", "+"), MathKey("→", action = MathKeyAction.CURSOR_RIGHT),
    MathKey("sinh", "sinh("), MathKey("cosh", "cosh("), MathKey("tanh", "tanh("),
    MathKey("e", "e"), MathKey("π", "pi"), MathKey("(", "("), MathKey(")", ")"), MathKey("↑", action = MathKeyAction.CURSOR_UP),
    MathKey("ln", "ln("), MathKey("log", "log("), MathKey("log₂", "log2("),
    MathKey("exp", "exp("), MathKey("abs", "abs("), MathKey("1/x", action = MathKeyAction.RECIPROCAL), MathKey("Next", action = MathKeyAction.NEXT), MathKey("↓", action = MathKeyAction.CURSOR_DOWN),
    MathKey("floor", "floor("), MathKey("ceil", "ceil("), MathKey("round", "round("), MathKey("x", "x"),
    MathKey(",", ","), MathKey("!", "!"), MathKey("%", "%"), MathKey("=", action = MathKeyAction.EQUALS),
)

private val limitApproaches = listOf(
    LimitApproach.BOTH to "Both sides",
    LimitApproach.LEFT to "From left",
    LimitApproach.RIGHT to "From right",
    LimitApproach.POSITIVE_INFINITY to "+∞",
    LimitApproach.NEGATIVE_INFINITY to "−∞",
)

/** Controller shared by the expression field and its on-screen keys. */
internal class MathInputState(initialText: String) {
    var value by mutableStateOf(TextFieldValue(initialText, TextRange(initialText.length)))
    var cursorAffinity by mutableStateOf(MathCursorAffinity.INNER)
    var onTextChange: (String) -> Unit = {}
    var onFocus: () -> Unit = {}
    private var cursorPositions: List<MathCursorStop> = emptyList()
    private var preferredVerticalX: Float? = null
    private var mathLiveEditor: MathLiveMathFieldWebView? = null

    fun attachMathLiveEditor(editor: MathLiveMathFieldWebView) {
        if (mathLiveEditor === editor) return
        mathLiveEditor = editor
        editor.setMathSource(value.text)
    }

    fun detachMathLiveEditor(editor: MathLiveMathFieldWebView) {
        if (mathLiveEditor === editor) mathLiveEditor = null
    }

    fun notifyMathLiveFocus() = onFocus()

    fun updateFromMathLive(asciiMath: String) {
        val normalized = normalizeMathLiveAscii(asciiMath)
        if (normalized == value.text) return
        value = TextFieldValue(normalized, TextRange(normalized.length))
        cursorAffinity = MathCursorAffinity.INNER
        onTextChange(normalized)
    }

    fun pressInMathLive(key: MathKey, answer: Double): Boolean =
        mathLiveEditor?.press(key, answer) ?: false

    fun focusMathLiveEditor() {
        mathLiveEditor?.focusMathField()
    }

    fun setCursorPositions(positions: List<MathCursorStop>) {
        cursorPositions = positions
    }

    fun sync(text: String) {
        if (value.text != text) {
            preferredVerticalX = null
            cursorAffinity = MathCursorAffinity.INNER
            value = TextFieldValue(text, TextRange(text.length))
            mathLiveEditor?.setMathSource(text)
        }
    }

    fun insert(token: String) {
        val from = value.selection.min.coerceIn(0, value.text.length)
        val to = value.selection.max.coerceIn(from, value.text.length)
        if (cursorAffinity == MathCursorAffinity.OUTSIDE_FRACTION && from == to && startsMathAtom(token)) {
            // A primary typed at the fraction's outer caret is multiplication by the whole
            // fraction. Add the visible product sign so it cannot be swallowed by the denominator.
            cursorAffinity = MathCursorAffinity.INNER
            replace(from, to, "×")
            insert(token)
            return
        }
        cursorAffinity = MathCursorAffinity.INNER
        val selected = value.text.substring(from, to)
        // Typing an implicit factor at a bare terminal denominator's right edge extends the
        // denominator: after `1/2`, the visible caret is under the bar, so x means `1/(2x)`.
        // Use an explicit × to multiply the completed fraction (`1/2 × x`).
        if (from == to && selected.isEmpty() && isImplicitFactorToken(token)) {
            val den = mathBareDenominatorRanges(value.text).firstOrNull {
                from in it || (from == value.text.length && from == it.last + 1)
            }
            if (den != null) {
                val s = den.first
                val e = den.last + 1
                val wrapped = value.text.substring(0, s) + "(" + value.text.substring(s, e) + ")" + value.text.substring(e)
                val caret = e + 1
                val updated = wrapped.substring(0, caret) + token + wrapped.substring(caret)
                value = TextFieldValue(updated, TextRange(caret + token.length))
                preferredVerticalX = null
                onTextChange(updated)
                return
            }
        }
        if (token.endsWith("(") && token != "(") {
            // Named functions auto-close (sin( → sin()); a bare ( stays honestly
            // open until the user types ), like GeoGebra/Wolfram input.
            if (selected.isNotEmpty()) replace(from, to, "$token$selected)", token.length + selected.length)
            else replace(from, to, token + ")", token.length)
        } else if (token == ")" && from == to && value.text.getOrNull(from) == ')') {
            // Function keys insert their matching close automatically. Typing `)` should
            // move across that close instead of producing an accidental extra bracket.
            cursorAffinity = MathCursorAffinity.INNER
            value = value.copy(selection = TextRange(from + 1))
        } else replace(from, to, token)
    }

    private fun isImplicitFactorToken(token: String): Boolean =
        (token.length == 1 && token[0].isLetter()) || token == "pi" || token == "Ans"

    private fun startsMathAtom(token: String): Boolean =
        isImplicitFactorToken(token) ||
            (token.length == 1 && token[0].isDigit()) ||
            token == "(" || token.endsWith("(")

    fun insertTemplate(prefix: String, suffix: String) {
        if (cursorAffinity == MathCursorAffinity.OUTSIDE_FRACTION) {
            val at = value.selection.max.coerceIn(0, value.text.length)
            cursorAffinity = MathCursorAffinity.INNER
            replace(at, at, "×")
        }
        val from = value.selection.min.coerceIn(0, value.text.length)
        val to = value.selection.max.coerceIn(from, value.text.length)
        val selected = value.text.substring(from, to)
        if (selected.isEmpty()) {
            if (prefix == "(" && suffix == ")/()") {
                val numeratorStart = operandStartBefore(value.text, from)
                if (numeratorStart != null) {
                    val numerator = value.text.substring(numeratorStart, from)
                    val insertion = "$numerator/()"
                    replace(numeratorStart, from, insertion, insertion.length - 1)
                    return
                }
                // With no operand, provide empty numerator and denominator slots.
                replace(from, to, "()/()", 1)
                return
            }
            replace(from, to, prefix + suffix, prefix.length)
            return
        }
        when (prefix) {
            "(" -> {
                // A selected expression becomes the numerator; leave the caret in the
                // denominator, as users expect from a fraction key.
                val insertion = "($selected)/()"
                replace(from, to, insertion, insertion.length - 1)
            }
            "^(" -> {
                val insertion = "($selected)^()"
                replace(from, to, insertion, insertion.length - 1)
            }
            "sqrt(" -> {
                val insertion = "sqrt($selected)"
                replace(from, to, insertion, "sqrt(".length + selected.length)
            }
            "root(" -> {
                val insertion = "root(,$selected)"
                replace(from, to, insertion, "root(".length)
            }
            else -> replace(from, to, prefix + selected + suffix, prefix.length + selected.length)
        }
    }

    fun insertPowerTemplate() {
        val from = value.selection.min.coerceIn(0, value.text.length)
        val to = value.selection.max.coerceIn(from, value.text.length)
        val selected = value.text.substring(from, to)
        if (selected.isNotEmpty()) {
            val insertion = "${powerBase(selected)}^()"
            replace(from, to, insertion, insertion.length - 1)
        } else if (operandStartBefore(value.text, from) == null) {
            // With no base yet, expose both slots and place the caret in the base.
            replace(from, to, "()^()", 1)
        } else {
            insertTemplate("^(", ")")
        }
    }

    fun moveToNextSlot() {
        val text = value.text
        val from = value.selection.max.coerceIn(0, text.length)
        val comma = text.indexOf(',', from)
        val fraction = text.indexOf("/(", from)
        val power = text.indexOf("^(", from)
        val closing = text.indexOf(')', from)
        // A caret inside a bare denominator (the `5` in `1/5`) exits past the fraction;
        // without this, Next would skip to a later `)` or the end and hop over slots.
        val denExit = mathBareDenominatorRanges(text)
            .firstOrNull { from in it }
            ?.let { it.last + 1 }
        val next = when {
            comma >= 0 && (fraction < 0 || comma < fraction) && (power < 0 || comma < power) -> comma + 1
            fraction >= 0 && (power < 0 || fraction < power) -> fraction + 2
            power >= 0 -> power + 2
            denExit != null -> denExit
            closing >= 0 -> closing + 1
            else -> text.length
        }
        cursorAffinity = MathCursorAffinity.INNER
        value = value.copy(selection = TextRange(next))
    }

    fun moveCursor(offset: Int, affinity: MathCursorAffinity = MathCursorAffinity.INNER) {
        preferredVerticalX = null
        cursorAffinity = affinity
        value = value.copy(selection = TextRange(offset.coerceIn(0, value.text.length)))
    }

    fun moveLeft() = moveHorizontal(left = true)

    fun moveRight() = moveHorizontal(left = false)

    /** Move to the immediately adjacent editable math stop in source/reading order.
     *
     * Do not filter these stops by screen x: the start of a fraction denominator is
     * naturally left of the numerator's end, and exponent/root slots also change rows.
     * Skipping those positions made ←/→ jump over editable parts of the expression.
     */
    private fun moveHorizontal(left: Boolean) {
        preferredVerticalX = null
        val collapsed = value.selection.collapsed
        val at = value.selection.end.coerceIn(0, value.text.length)
        if (collapsed && left && cursorAffinity == MathCursorAffinity.OUTSIDE_FRACTION) {
            cursorAffinity = MathCursorAffinity.INNER
            return
        }
        if (collapsed && !left && cursorAffinity == MathCursorAffinity.OUTSIDE_FRACTION) return
        if (collapsed && !left && cursorAffinity == MathCursorAffinity.INNER &&
            mathBareDenominatorRanges(value.text).any { it.last + 1 == at && at == value.text.length }
        ) {
            // At a terminal bare fraction the text offset is shared by the denominator end
            // and the baseline after the fraction. Right arrow visits that outer stop first.
            cursorAffinity = MathCursorAffinity.OUTSIDE_FRACTION
            return
        }
        cursorAffinity = MathCursorAffinity.INNER
        val current = if (left) value.selection.min else value.selection.max
        val ordered = mathCursorStops(value.text)
            .filter { if (left) it < current else it > current }
            .let { if (left) it.sortedDescending() else it.sorted() }
        moveCursor(ordered.firstOrNull() ?: if (left) 0 else value.text.length)
    }

    fun moveUp() = moveVertically(up = true)

    fun moveDown() = moveVertically(up = false)

    private fun moveVertically(up: Boolean) {
        val currentOffset = value.selection.end
        val current = cursorPositions.firstOrNull { it.offset == currentOffset && it.affinity == cursorAffinity }
            ?: cursorPositions.minByOrNull { kotlin.math.abs(it.offset - currentOffset) }
        val preferredX = preferredVerticalX ?: current?.x?.also { preferredVerticalX = it } ?: 0f
        val structuralRange = if (cursorAffinity == MathCursorAffinity.OUTSIDE_FRACTION) null
        else mathVerticalTargetRange(value.text, currentOffset, up)
        if (structuralRange != null) {
            val structuralStop = cursorPositions.asSequence()
                .filter { it.offset in structuralRange && it.affinity == MathCursorAffinity.INNER }
                .minWithOrNull(
                    compareBy<MathCursorStop> { kotlin.math.abs(it.x - preferredX) }
                        .thenBy { kotlin.math.abs(it.offset - currentOffset) },
                )
            val targetOffset = structuralStop?.offset ?: if (cursorPositions.isEmpty()) {
                mathCursorStops(value.text)
                    .filter { it in structuralRange }
                    .let { stops -> if (up) stops.maxOrNull() else stops.minOrNull() }
            } else null
            if (targetOffset != null) {
                cursorAffinity = MathCursorAffinity.INNER
                value = value.copy(selection = TextRange(targetOffset))
                return
            }
        }
        current ?: return
        if (cursorPositions.isEmpty()) return
        // Cluster stops into visual rows by their vertical centre — heights vary wildly
        // (nested fraction rows are shorter than outer ones), so rows are positional bands.
        val heights = cursorPositions.map { it.bottom - it.top }.sorted()
        val typical = heights.getOrElse(heights.size / 2) { 0f }
        val tolerance = maxOf(3f, typical * 0.22f)
        val bands = mutableListOf<MutableList<MathCursorStop>>()
        cursorPositions.sortedBy { (it.top + it.bottom) / 2f }.forEach { stop ->
            val center = (stop.top + stop.bottom) / 2f
            val band = bands.lastOrNull()
            val bandCenter = band?.let { b -> b.sumOf { (it.top + it.bottom) / 2.0 }.toFloat() / b.size }
            if (band != null && bandCenter != null && kotlin.math.abs(bandCenter - center) <= tolerance) {
                band += stop
            } else {
                bands += mutableListOf(stop)
            }
        }
        fun centerOf(band: List<MathCursorStop>) =
            band.sumOf { (it.top + it.bottom) / 2.0 }.toFloat() / band.size
        val bandCenters = bands.map(::centerOf)
        // A stop whose extent swallows several band centres spans multiple rows (a fraction
        // bar, a tall construct) — it can be the caret's current spot but never a target.
        val rows = bands.mapNotNull { band ->
            val members = band.filter { stop ->
                bandCenters.count { c -> c > stop.top + 1f && c < stop.bottom - 1f } <= 1
            }
            members.takeIf { it.isNotEmpty() }?.let { centerOf(it) to it }
        }
        if (rows.isEmpty()) return
        val currentCenter = (current.top + current.bottom) / 2f
        val epsilon = tolerance * 0.5f
        val target = (if (up) rows.filter { it.first < currentCenter - epsilon }.maxByOrNull { it.first }
        else rows.filter { it.first > currentCenter + epsilon }.minByOrNull { it.first }) ?: return
        val next = target.second.minWithOrNull(
            compareBy<MathCursorStop> { kotlin.math.abs(it.x - preferredX) }
                .thenBy { kotlin.math.abs(it.offset - currentOffset) },
        ) ?: return
        cursorAffinity = next.affinity
        value = value.copy(selection = TextRange(next.offset))
    }

    fun reciprocal() {
        val from = value.selection.min.coerceIn(0, value.text.length)
        val to = value.selection.max.coerceIn(from, value.text.length)
        if (from != to) {
            val selected = value.text.substring(from, to)
            replace(from, to, "1/($selected)", "1/(".length + selected.length)
            return
        }
        val start = operandStartBefore(value.text, from)
        if (start == null) insertTemplate("1/(", ")")
        else {
            val operand = value.text.substring(start, from)
            replace(start, from, "1/($operand)", "1/(".length + operand.length)
        }
    }

    fun applyPower(exponent: Int) {
        val from = value.selection.min.coerceIn(0, value.text.length)
        val to = value.selection.max.coerceIn(from, value.text.length)
        if (from != to) {
            val selected = value.text.substring(from, to)
            val insertion = "${powerBase(selected)}^$exponent"
            replace(from, to, insertion)
            return
        }
        val start = operandStartBefore(value.text, from)
        if (start == null) insertTemplate("(", ")^$exponent")
        else {
            val operand = value.text.substring(start, from)
            val insertion = "${powerBase(operand)}^$exponent"
            replace(start, from, insertion)
        }
    }

    fun backspace() {
        val from = value.selection.min.coerceIn(0, value.text.length)
        val to = value.selection.max.coerceIn(from, value.text.length)
        if (from != to) replace(from, to, "")
        else if (from > 0) {
            val text = value.text
            // Remove an untouched auto-paired function/template in one action. This
            // avoids leaving `sqrt)`, `root(,)`, or `sin(` after deleting an empty slot.
            val firstFraction = text.indexOf("()/()").takeIf { it >= 0 }
            val blankFraction = firstFraction?.let { first ->
                generateSequence(first) { previous -> text.indexOf("()/()", previous + 1).takeIf { it >= 0 } }
                    .firstOrNull { from in (it + 1)..(it + 4) }
            }
            val firstPower = text.indexOf("()^()").takeIf { it >= 0 }
            val blankPower = firstPower?.let { first ->
                generateSequence(first) { previous -> text.indexOf("()^()", previous + 1).takeIf { it >= 0 } }
                    .firstOrNull { from in (it + 1)..(it + 4) }
            }
            val rootStart = text.lastIndexOf("root(", (from - 1).coerceAtLeast(0))
            val blankRoot = rootStart >= 0 && from == rootStart + "root(".length && text.startsWith("root(,)", rootStart)
            if (blankFraction != null) {
                replace(blankFraction, blankFraction + "()/()".length, "")
            } else if (blankPower != null) {
                replace(blankPower, blankPower + "()^()".length, "")
            } else if (blankRoot) {
                replace(rootStart, rootStart + "root(,)".length, "")
            } else if (text.getOrNull(from - 1) == '(' && text.getOrNull(from) == ')') {
                var start = from - 1
                while (start > 0 && (text[start - 1].isLetter() || text[start - 1] == '_')) start--
                if (start < from - 1) {
                    replace(start, from + 1, "")
                } else if (start > 0 && text[start - 1] == '^') {
                    replace(start - 1, from + 1, "")
                } else {
                    replace(from - 1, from + 1, "")
                }
            } else if (text[from - 1] == '(' && text.getOrNull(from) != ')' && text.indexOf(')', from) >= 0) {
                // Deleting only the `(` of a non-empty group or call would leave `sinx)`, which is
                // not math any more. Step back over it instead.
                moveLeft()
            } else if (text.startsWith("root(,)") && from == "root(".length) {
                replace(from - "root(".length, from + 2, "")
            } else if (from == 1 && text.startsWith("()/()")) {
                replace(0, "()/()".length, "")
            } else if (text[from - 1] == ')' && matchingOpen(text, from - 1) != null) {
                // The renderer always draws a closing bracket, even for an unclosed group, so
                // deleting a `)` changes nothing on screen and the key looks dead. Step back inside
                // the group instead; a stray `)` with no opener is still deleted below.
                moveLeft()
            } else replace(from - 1, from, "")
        }
    }

    fun clear() = replace(0, value.text.length, "")

    fun setText(text: String) = replace(0, value.text.length, text)

    private fun replace(from: Int, to: Int, token: String, cursorOffset: Int = token.length) {
        preferredVerticalX = null
        cursorAffinity = MathCursorAffinity.INNER
        val updated = value.text.replaceRange(from, to, token)
        val cursor = from + cursorOffset
        value = TextFieldValue(updated, TextRange(cursor))
        onTextChange(updated)
    }
}

/** Keep a simple factor visually clean (`x^2`), grouping only compound bases. */
internal fun normalizeMathLiveAscii(source: String): String {
    val normalized = source.trim()
        .replace('×', '*')
        .replace('·', '*')
        .replace('÷', '/')
        .replace('−', '-')
        .replace("π", "pi")
        .replace("τ", "tau")
        .replace("□", "")
        .replace("?", "")
        .replace(Regex("(?i)\\blog_\\{?(\\d+)\\}?\\s*\\(")) { match ->
            "log${match.groupValues[1]}("
        }
    return normalizeMathLiveRoots(normalized)
}

private fun normalizeMathLiveRoots(source: String): String {
    val namePattern = Regex("(?i)\\b(?:root|nroot)\\s*\\(")
    fun closingParen(text: String, open: Int): Int? {
        var depth = 0
        for (index in open until text.length) {
            when (text[index]) {
                '(' -> depth++
                ')' -> if (--depth == 0) return index
            }
        }
        return null
    }

    val out = StringBuilder(source.length)
    var cursor = 0
    while (cursor < source.length) {
        val match = namePattern.find(source, cursor)
        if (match == null) {
            out.append(source.substring(cursor))
            return out.toString()
        }
        out.append(source, cursor, match.range.first)
        val firstOpen = match.range.last
        val firstClose = closingParen(source, firstOpen)
        val secondOpen = firstClose?.let { close ->
            (close + 1 until source.length).firstOrNull { !source[it].isWhitespace() }
        }
        val secondClose = if (secondOpen != null && source[secondOpen] == '(') closingParen(source, secondOpen) else null
        if (firstClose != null && secondOpen != null && secondClose != null && source[secondOpen] == '(') {
            val order = source.substring(firstOpen + 1, firstClose)
            val radicand = source.substring(secondOpen + 1, secondClose)
            out.append("root(").append(order).append(',').append(radicand).append(')')
            cursor = secondClose + 1
        } else {
            out.append(match.value)
            cursor = match.range.last + 1
        }
    }
    return out.toString()
}

internal class MathLiveMathFieldWebView(
    context: Context,
    state: MathInputState,
) : WebView(context) {
    private var editorState: MathInputState? = state
    private var pageReady = false
    private var latestSource = state.value.text
    private var mathTextColor = AndroidColor.WHITE
    private var mathAccentColor = 0xFFFFADC5.toInt()

    init {
        setBackgroundColor(AndroidColor.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        settings.javaScriptEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = false
        settings.blockNetworkLoads = true
        addJavascriptInterface(MathBridge(), "NativeMathLive")
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                if (url?.endsWith("/mathlive/editor.html") == true) markPageReady()
            }
        }
        loadUrl("file:///android_asset/mathlive/editor.html")
    }

    override fun onCheckIsTextEditor(): Boolean = false

    fun bind(state: MathInputState) {
        if (editorState !== state) {
            editorState?.detachMathLiveEditor(this)
            editorState = state
        }
        latestSource = state.value.text
        if (pageReady) state.attachMathLiveEditor(this)
    }

    fun setMathSource(source: String) {
        latestSource = source
        if (!pageReady) return
        val latex = if (source.isBlank()) "" else runCatching { mathSourceToLatex(source) }.getOrDefault("")
        evaluateJavascript("window.XNotesMathLive && window.XNotesMathLive.setLatex(${JSONObject.quote(latex)})", null)
    }

    fun setMathColors(textArgb: Int, accentArgb: Int) {
        mathTextColor = textArgb
        mathAccentColor = accentArgb
        if (!pageReady) return
        applyMathColors()
    }

    private fun applyMathColors() {
        fun cssColor(argb: Int) = String.format(Locale.US, "#%06X", 0xFFFFFF and argb)
        evaluateJavascript(
            "window.XNotesMathLive && window.XNotesMathLive.setColors(${JSONObject.quote(cssColor(mathTextColor))}, ${JSONObject.quote(cssColor(mathAccentColor))})",
            null,
        )
    }

    fun focusMathField() {
        if (pageReady) evaluateJavascript("document.getElementById('formula').focus()", null)
    }

    fun press(key: MathKey, answer: Double): Boolean {
        if (!pageReady || key.action == MathKeyAction.EQUALS) return false
        val (action, value) = when (key.action) {
            MathKeyAction.CLEAR -> "clear" to ""
            MathKeyAction.DELETE -> "delete" to ""
            MathKeyAction.ANSWER -> "insert" to latexForMathKey(if (answer.isFinite()) formatMathValue(answer) else "Ans")
            MathKeyAction.FRACTION -> "fraction" to ""
            MathKeyAction.POWER -> "power" to ""
            MathKeyAction.SQUARE -> "square" to ""
            MathKeyAction.CUBE -> "cube" to ""
            MathKeyAction.SQUARE_ROOT -> "sqrt" to ""
            MathKeyAction.NTH_ROOT -> "root" to ""
            MathKeyAction.RECIPROCAL -> "reciprocal" to ""
            MathKeyAction.CURSOR_LEFT -> "left" to ""
            MathKeyAction.CURSOR_RIGHT -> "right" to ""
            MathKeyAction.CURSOR_UP -> "up" to ""
            MathKeyAction.CURSOR_DOWN -> "down" to ""
            MathKeyAction.NEXT -> "next" to ""
            MathKeyAction.EQUALS -> return false
            MathKeyAction.INSERT -> if (key.token == "/") "fraction" to "" else "insert" to latexForMathKey(key.token)
        }
        evaluateJavascript(
            "window.XNotesMathLive && window.XNotesMathLive.press(${JSONObject.quote(action)}, ${JSONObject.quote(value)})",
            null,
        )
        return true
    }

    fun release() {
        editorState?.detachMathLiveEditor(this)
        editorState = null
        stopLoading()
        removeJavascriptInterface("NativeMathLive")
        loadUrl("about:blank")
        destroy()
    }

    private fun markPageReady() {
        if (pageReady) return
        pageReady = true
        applyMathColors()
        editorState?.attachMathLiveEditor(this)
    }

    private fun latexForMathKey(token: String): String = when (token) {
        "pi" -> "\\pi "
        "Ans", "ans" -> "\\mathrm{ans}"
        "*" -> "\\cdot "
        "×" -> "\\cdot "
        "÷" -> "\\div "
        "−" -> "-"
        else -> {
            if (!token.endsWith("(")) token
            else {
                val name = token.dropLast(1)
                when (name) {
                    "asin" -> "\\arcsin(#?)"
                    "acos" -> "\\arccos(#?)"
                    "atan" -> "\\arctan(#?)"
                    "log2" -> "\\log_{2}(#?)"
                    "abs", "floor", "ceil", "round" -> "\\operatorname{$name}(#?)"
                    else -> "\\$name(#?)"
                }
            }
        }
    }

    private inner class MathBridge {
        @JavascriptInterface
        fun onReady() {
            post { markPageReady() }
        }

        @JavascriptInterface
        fun onValue(asciiMath: String) {
            post { editorState?.updateFromMathLive(asciiMath) }
        }

        @JavascriptInterface
        fun onFocus() {
            post { editorState?.notifyMathLiveFocus() }
        }

    }
}

private fun powerBase(expression: String): String =
    if (isSingleMathAtom(expression)) expression else "($expression)"

private fun isSingleMathAtom(expression: String): Boolean {
    var atom = expression.trim()
    while (atom.lastOrNull() == '!' || atom.lastOrNull() == '%') atom = atom.dropLast(1)
    if (atom.isEmpty()) return false
    if (atom.matches(Regex("(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?|[A-Za-z_][A-Za-z_0-9]*|[πτ]"))) return true
    if (atom.last() != ')') return false
    val opening = matchingOpen(atom, atom.lastIndex) ?: return false
    if (opening == 0) return true
    val name = atom.substring(0, opening)
    return name.firstOrNull()?.isLetter() == true && name.all { it.isLetterOrDigit() || it == '_' }
}

/** Index of the `(` that closes at [closeIndex], or null when that `)` has no opener. */
private fun matchingOpen(text: String, closeIndex: Int): Int? {
    var depth = 0
    var index = closeIndex
    while (index >= 0) {
        when (text[index]) {
            ')' -> depth++
            '(' -> if (--depth == 0) return index
        }
        index--
    }
    return null
}

/** Finds the complete visible operand before the caret so reciprocal wraps x² as 1/(x²). */
private fun operandStartBefore(text: String, cursor: Int): Int? {
    var end = cursor.coerceIn(0, text.length)
    while (end > 0 && text[end - 1].isWhitespace()) end--
    if (end == 0) return null

    fun atomStart(at: Int): Int? {
        var index = at - 1
        if (index < 0) return null
        if (text[index] == ')') {
            var depth = 0
            while (index >= 0) {
                when (text[index]) {
                    ')' -> depth++
                    '(' -> if (--depth == 0) {
                        var start = index
                        var name = index
                        while (name > 0 && (text[name - 1].isLetterOrDigit() || text[name - 1] == '_')) name--
                        if (name < index && text[name].isLetter()) start = name
                        return start
                    }
                }
                index--
            }
            return null
        }
        if (!(text[index].isLetterOrDigit() || text[index] == '_' || text[index] == '.' || text[index] == 'π' || text[index] == 'τ')) return null
        while (index > 0 && (text[index - 1].isLetterOrDigit() || text[index - 1] == '_' || text[index - 1] == '.' || text[index - 1] == 'π' || text[index - 1] == 'τ')) index--
        return index
    }

    var start = atomStart(end) ?: return null
    while (start > 0) {
        when (text[start - 1]) {
            '!' , '%' -> start--
            '^' -> start = atomStart(start - 1) ?: break
            else -> break
        }
    }
    if (start > 0 && text[start - 1] in "+-" &&
        (start - 1 == 0 || text[start - 2] in "+-*/^(,")) {
        start--
    }
    return start
}

@Composable
internal fun MathToolsDialog(
    onDismiss: () -> Unit,
    onInsertGraph: (ByteArray) -> Boolean,
) {
    var tab by remember { mutableIntStateOf(0) }
    var calculation by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf(Double.NaN) }
    var functions by remember { mutableStateOf(listOf(FunctionRow(1, ""))) }
    var nextFunctionId by remember { mutableIntStateOf(2) }
    var activeFunctionId by remember { mutableIntStateOf(1) }
    var approachAtText by remember { mutableStateOf("0") }
    var approach by remember { mutableStateOf(LimitApproach.BOTH) }
    var limitResult by remember { mutableStateOf<LimitEstimate?>(null) }
    val context = LocalContext.current

    val calculator = remember(calculation) { runCatching { FunctionExpression.parse(calculation) }.getOrNull() }
    val calcValue = calculator
        ?.takeUnless { it.usesX }
        ?.let { runCatching { it.evaluate(answer = answer) }.getOrNull() }
        ?.takeIf { it.isFinite() }

    fun updateFunction(id: Int, expression: String) {
        functions = functions.map { if (it.id == id) it.copy(expression = expression) else it }
        limitResult = null
    }

    fun selectFunction(id: Int) {
        activeFunctionId = id
        limitResult = null
    }

    fun addFunction() {
        if (functions.size >= MAX_FUNCTIONS) return
        val id = nextFunctionId++
        functions = functions + FunctionRow(id, "")
        activeFunctionId = id
        limitResult = null
    }

    fun removeFunction(id: Int) {
        if (functions.size <= 1) return
        val remaining = functions.filterNot { it.id == id }
        functions = remaining
        if (activeFunctionId == id) activeFunctionId = remaining.first().id
        limitResult = null
    }

    SheetDialog(
        title = "Math",
        onDismiss = onDismiss,
        width = 960.dp,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        action = { PanelChip("Close", onClick = onDismiss) },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PanelSegmented(listOf("Calculator", "Function"), tab, { tab = it }, sunken = false)
                if (tab == 0) {
                    CalculatorPane(
                        calculation = calculation,
                        onCalculationChange = { calculation = it },
                        answer = answer,
                        value = calcValue,
                        onEquals = {
                            // Like a real calculator, = makes the result the new Ans so the
                            // Ans key is useful straight away instead of inserting a bare "ans".
                            calcValue?.let { answer = it }
                        },
                        onCopy = {
                            if (calcValue != null) {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Math result", formatMathValue(calcValue)))
                            }
                        },
                    )
                } else {
                    FunctionPane(
                        functions = functions,
                        activeFunctionId = activeFunctionId,
                        answer = answer,
                        onFunctionChange = ::updateFunction,
                        onSelectFunction = ::selectFunction,
                        onAddFunction = ::addFunction,
                        onRemoveFunction = ::removeFunction,
                        approachAtText = approachAtText,
                        onApproachAtChange = { approachAtText = it; limitResult = null },
                        approach = approach,
                        onApproachChange = { approach = it; limitResult = null },
                        limitResult = limitResult,
                        onLimitResult = { limitResult = it },
                        onInsertGraph = onInsertGraph,
                        onDismiss = onDismiss,
                    )
                }
            }
        },
    )
}

@Composable
private fun CalculatorPane(
    calculation: String,
    onCalculationChange: (String) -> Unit,
    answer: Double,
    value: Double?,
    onEquals: () -> Unit,
    onCopy: () -> Unit,
) {
    val editor = rememberMathInputState(calculation, onCalculationChange)
    val parsedCalculation = remember(calculation) { runCatching { FunctionExpression.parse(calculation) }.getOrNull() }
    var submittedInvalid by remember(calculation) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MathExpressionField(
            editor,
            placeholder = "0",
            error = if (!submittedInvalid || calculation.isBlank() || mathHasOpenSlots(calculation)) null else when {
                parsedCalculation?.usesX == true -> "Use the Function tab for expressions in x"
                parsedCalculation?.usesAnswer == true && answer.isNaN() -> "There is no stored answer yet"
                parsedCalculation != null -> "This expression has no finite result"
                else -> "Check the expression"
            },
            result = value,
            onCopy = onCopy,
        )
        MathKeypad { key ->
            if (key.action == MathKeyAction.EQUALS) {
                if (value != null) {
                    submittedInvalid = false
                    onEquals()
                } else {
                    submittedInvalid = calculation.isNotBlank()
                }
            } else {
                submittedInvalid = false
                editor.press(key, answer)
            }
        }
    }
}

@Composable
private fun FunctionPane(
    functions: List<FunctionRow>,
    activeFunctionId: Int,
    answer: Double,
    onFunctionChange: (Int, String) -> Unit,
    onSelectFunction: (Int) -> Unit,
    onAddFunction: () -> Unit,
    onRemoveFunction: (Int) -> Unit,
    approachAtText: String,
    onApproachAtChange: (String) -> Unit,
    approach: LimitApproach,
    onApproachChange: (LimitApproach) -> Unit,
    limitResult: LimitEstimate?,
    onLimitResult: (LimitEstimate?) -> Unit,
    onInsertGraph: (ByteArray) -> Boolean,
    onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    var approachMenuOpen by remember { mutableStateOf(false) }
    var graphXUnit by remember { mutableStateOf<Float?>(null) }
    var graphYUnit by remember { mutableStateOf<Float?>(null) }
    val parsedFunctions = remember(functions, palette.accent) {
        functions.mapIndexedNotNull { index, row ->
            val expression = runCatching { FunctionExpression.parse(row.expression) }.getOrNull() ?: return@mapIndexedNotNull null
            ParsedFunction(functionLabel(index), expression, functionColor(index, palette.accent))
        }
    }
    val plot = remember(parsedFunctions) { createPlot(parsedFunctions) }
    var traceX by remember(plot) { mutableStateOf<Double?>(null) }
    var valueTableOpen by remember { mutableStateOf(false) }
    var graphInsertError by remember(plot) { mutableStateOf(false) }
    var renderedGraphSvg by remember(plot, graphXUnit, graphYUnit, palette.text) { mutableStateOf<String?>(null) }
    val activeRow = functions.firstOrNull { it.id == activeFunctionId }
    val activeExpression = remember(activeRow?.expression) {
        activeRow?.expression?.let { runCatching { FunctionExpression.parse(it) }.getOrNull() }
    }
    val activeEditor = rememberMathInputState(activeRow?.expression.orEmpty()) { expression ->
        activeRow?.let { onFunctionChange(it.id, expression) }
    }
    // The limit point uses the same keypad as the function expression: whichever math
    // field was focused last receives the keys.
    var keypadOnLimit by remember { mutableStateOf(false) }
    val limitEditor = rememberMathInputState(approachAtText, onApproachAtChange)
    val limitExpression = remember(approachAtText) {
        runCatching { FunctionExpression.parse(approachAtText) }.getOrNull()
    }
    val limitAt = limitExpression
        ?.takeUnless { it.usesX }
        ?.let { runCatching { it.evaluate(answer = answer) }.getOrNull() }
        ?.takeIf { it.isFinite() }
    val needsLimitPoint = approach != LimitApproach.POSITIVE_INFINITY && approach != LimitApproach.NEGATIVE_INFINITY
    val limitValid = activeExpression != null && (!needsLimitPoint || limitAt != null)
    val activeFunctionName = functionLabel(functions.indexOfFirst { it.id == activeFunctionId }).substringBefore('(')
    val functionValueAtPoint = if (activeExpression != null && limitAt != null) {
        runCatching { activeExpression.evaluate(limitAt, answer = answer) }.getOrNull()
    } else null

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    functions.forEachIndexed { index, row ->
                        val color = functionColor(index, palette.accent).toComposeColor()
                        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
                        PanelChip(functionLabel(index), selected = row.id == activeFunctionId, onClick = { onSelectFunction(row.id) })
                    }
                    Spacer(Modifier.weight(1f))
                    if (functions.size > 1) PanelChip("−", onClick = { onRemoveFunction(activeFunctionId) })
                    PanelChip("+", enabled = functions.size < MAX_FUNCTIONS, onClick = onAddFunction)
                }
                MathExpressionField(
                    activeEditor,
                    error = activeRow?.expression?.takeIf { it.isNotBlank() }?.let { expression ->
                        if (activeExpression == null && !mathHasOpenSlots(expression)) "Check this function" else null
                    },
                    onFocus = { keypadOnLimit = false },
                )
            }
        }

        MathKeypad(keyHeight = 26.dp) { key ->
            if (key.action == MathKeyAction.EQUALS) return@MathKeypad
            val target = if (keypadOnLimit && needsLimitPoint) limitEditor else activeEditor
            target.press(key, answer)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelCard(Modifier.weight(1f), padding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, top = 10.dp, end = 10.dp, bottom = 10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PanelCaption("Limit · ${functionLabel(functions.indexOfFirst { it.id == activeFunctionId })}")
                    if (needsLimitPoint) {
                        MathExpressionField(
                            limitEditor,
                            placeholder = "x →",
                            error = if (approachAtText.isNotBlank() && limitAt == null) "Enter a number" else null,
                            result = limitAt,
                            onFocus = { keypadOnLimit = true },
                        )
                    } else {
                        Text("As x approaches ${if (approach == LimitApproach.POSITIVE_INFINITY) "+∞" else "−∞"}", color = palette.text.toComposeColor(), fontSize = 13.sp)
                    }
                    if (needsLimitPoint && activeExpression != null && limitAt != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "$activeFunctionName(${formatMathValue(limitAt)})",
                                color = palette.textDim.toComposeColor(),
                                fontSize = 13.sp,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                "= ${functionValueAtPoint?.let(::formatMathValue) ?: "Undefined"}",
                                color = palette.text.toComposeColor(),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box {
                            PanelChip("${approach.label()} ▾", onClick = { approachMenuOpen = true })
                            DropdownMenu(
                                expanded = approachMenuOpen,
                                onDismissRequest = { approachMenuOpen = false },
                                containerColor = panelColors().sheet,
                            ) {
                                limitApproaches.forEach { (choice, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label, color = palette.text.toComposeColor()) },
                                        onClick = { onApproachChange(choice); approachMenuOpen = false },
                                    )
                                }
                            }
                        }
                        SheetButton(
                            "Calculate",
                            modifier = Modifier.weight(1f),
                            kind = ButtonKind.CONFIRM,
                            enabled = limitValid,
                        ) {
                            val expression = activeExpression ?: return@SheetButton
                            onLimitResult(estimateLimit(expression, approach, limitAt ?: 0.0))
                        }
                    }
                    if (limitResult != null) Text(formatLimitEstimate(limitResult), color = palette.text.toComposeColor(), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
            PanelCard(Modifier.weight(1f), padding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, top = 10.dp, end = 10.dp, bottom = 10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PanelCaption("Graph")
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PanelChip(
                            "Trace",
                            selected = traceX != null,
                            enabled = plot != null,
                            onClick = {
                                traceX = if (traceX == null) plot?.let { (it.minX + it.maxX) / 2.0 } else null
                            },
                        )
                        PanelChip("Table", enabled = activeExpression != null) { valueTableOpen = true }
                        SheetButton(
                            "Insert graph",
                            modifier = Modifier.weight(1f),
                            kind = ButtonKind.CONFIRM,
                            enabled = plot?.curves?.isNotEmpty() == true && renderedGraphSvg != null,
                        ) {
                            val svg = renderedGraphSvg ?: return@SheetButton
                            graphInsertError = !onInsertGraph(svg.toByteArray(Charsets.UTF_8))
                            if (!graphInsertError) onDismiss()
                        }
                    }
                    traceX?.let { x ->
                        val readout = parsedFunctions.joinToString("   ") { function ->
                            val value = runCatching { function.expression.evaluate(x, answer = answer) }.getOrNull()
                            "${function.label.substringBefore('(')}(${formatMathValue(x)})=${value?.let(::formatMathValue) ?: "Undefined"}"
                        }
                        Text(
                            readout,
                            color = palette.text.toComposeColor(),
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (plot != null) {
                        FunctionPlotPreview(
                            plot,
                            palette.text,
                            graphXUnit,
                            graphYUnit,
                            traceX,
                            onTraceXChange = { traceX = it },
                            onGraphSvg = { renderedGraphSvg = it },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GraphUnitStepper(
                                "x",
                                graphXUnit,
                                auto = (GRAPH_EXPORT_WIDTH - 48f) / (plot.maxX - plot.minX).toFloat(),
                                onChange = { graphXUnit = it },
                                modifier = Modifier.weight(1f),
                            )
                            GraphUnitStepper(
                                "y",
                                graphYUnit,
                                auto = (GRAPH_EXPORT_HEIGHT - 40f) / (plot.maxY - plot.minY).toFloat(),
                                onChange = { graphYUnit = it },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else Spacer(Modifier.fillMaxWidth().height(165.dp))
                    if (graphInsertError) {
                        Text(
                            "Could not place this graph. It is still here so you can try again.",
                            color = palette.textDim.toComposeColor(),
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
    if (valueTableOpen) {
        activeExpression?.let { expression ->
            FunctionValueTableDialog(
                functionName = activeFunctionName,
                expression = expression,
                centerX = limitAt ?: 0.0,
                answer = answer,
                onDismiss = { valueTableOpen = false },
            )
        }
    }
}

@Composable
private fun FunctionValueTableDialog(
    functionName: String,
    expression: FunctionExpression,
    centerX: Double,
    answer: Double,
    onDismiss: () -> Unit,
) {
    var step by remember(expression.source, centerX) { mutableStateOf(1.0) }
    val steps = listOf(0.1, 0.5, 1.0, 2.0, 5.0)
    val rows = remember(expression, centerX, step, answer) { functionValueRows(expression, centerX, step, answer) }
    SheetDialog(
        title = "Value table",
        text = "$functionName(x), centered at x = ${formatMathValue(centerX)}",
        onDismiss = onDismiss,
        action = { PanelChip("Close", onClick = onDismiss) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Step", color = LocalPalette.current.textDim.toComposeColor(), fontSize = 13.sp)
                steps.forEach { choice ->
                    PanelChip(formatMathValue(choice), selected = step == choice) { step = choice }
                }
            }
            PanelCard(Modifier.fillMaxWidth()) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("x", color = LocalPalette.current.textDim.toComposeColor(), fontWeight = FontWeight.Medium)
                        Text("$functionName(x)", color = LocalPalette.current.textDim.toComposeColor(), fontWeight = FontWeight.Medium)
                    }
                    rows.forEachIndexed { index, row ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(formatMathValue(row.x), color = LocalPalette.current.text.toComposeColor())
                            Text(row.value?.let(::formatMathValue) ?: "Undefined", color = LocalPalette.current.text.toComposeColor())
                        }
                        if (index < rows.lastIndex) MenuDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun MathKeypad(
    keyHeight: androidx.compose.ui.unit.Dp = 38.dp,
    onKey: (MathKey) -> Unit,
) {
    MathKeyboard(calculatorKeys, columns = 8, keyHeight = keyHeight, onKey = onKey)
}

@Composable
private fun MathKeyboard(
    keys: List<MathKey>,
    columns: Int,
    keyHeight: androidx.compose.ui.unit.Dp,
    onKey: (MathKey) -> Unit,
) {
    val rows = (keys.size + columns - 1) / columns
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxWidth().height((rows * keyHeight.value + (rows - 1) * 4).dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(keys) { key ->
            MathKeyButton(key, Modifier.fillMaxWidth().height(keyHeight)) { onKey(key) }
        }
    }
}

@Composable
private fun MathKeyButton(key: MathKey, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val emphasized = key.action == MathKeyAction.EQUALS
    val quiet = key.action == MathKeyAction.CLEAR || key.action == MathKeyAction.DELETE
    val numeric = key.label.length == 1 && (key.label.first().isDigit() || key.label == ".")
    val operator = key.label in setOf("÷", "×", "−", "+", "(", ")", ",", "!", "%")
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
    // Press feedback is a colour change only. The key never changes size, and there is no ripple
    // (its white flash read as a glitch), so nothing on screen moves when a key is tapped.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val base = when {
        emphasized -> palette.selectionBackground.toComposeColor()
        numeric -> panelColors().raised
        quiet -> panelColors().raised
        operator -> panelColors().card
        else -> panelColors().raised
    }
    val fill by animateColorAsState(
        if (pressed) androidx.compose.ui.graphics.lerp(base, palette.accent.toComposeColor(), 0.35f) else base,
        tween(if (pressed) 40 else 120),
        label = "mathKeyFill",
    )
    Box(
        modifier
            .clip(shape)
            .background(fill)
            .then(if (emphasized) Modifier else Modifier.border(1.dp, palette.border.toComposeColor(), shape))
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            key.label,
            color = if (emphasized) palette.selectionForeground.toComposeColor() else palette.text.toComposeColor(),
            fontSize = when {
                numeric -> 17.sp
                key.label.length > 4 -> 11.sp
                key.label.length > 3 -> 12.sp
                key.label.length == 1 -> 15.sp
                else -> 13.sp
            },
            fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

private fun MathInputState.press(key: MathKey, answer: Double = Double.NaN) {
    if (pressInMathLive(key, answer)) return
    when (key.action) {
        MathKeyAction.CLEAR -> clear()
        MathKeyAction.DELETE -> backspace()
        MathKeyAction.ANSWER -> insert(if (answer.isFinite()) formatMathValue(answer) else "ans")
        MathKeyAction.FRACTION -> insertTemplate("(", ")/()")
        MathKeyAction.POWER -> insertPowerTemplate()
        MathKeyAction.SQUARE -> applyPower(2)
        MathKeyAction.CUBE -> applyPower(3)
        MathKeyAction.SQUARE_ROOT -> insertTemplate("sqrt(", ")")
        MathKeyAction.NTH_ROOT -> insertTemplate("root(", ",)")
        MathKeyAction.RECIPROCAL -> reciprocal()
        MathKeyAction.CURSOR_LEFT -> moveLeft()
        MathKeyAction.CURSOR_RIGHT -> moveRight()
        MathKeyAction.CURSOR_UP -> moveUp()
        MathKeyAction.CURSOR_DOWN -> moveDown()
        MathKeyAction.NEXT -> moveToNextSlot()
        MathKeyAction.EQUALS -> Unit
        MathKeyAction.INSERT -> insert(key.token)
    }
}

@Composable
private fun MathExpressionField(
    state: MathInputState,
    placeholder: String? = null,
    error: String? = null,
    result: Double? = null,
    onCopy: (() -> Unit)? = null,
    onFocus: ((MathInputState) -> Unit)? = null,
) {
    val palette = LocalPalette.current
    var focused by remember { mutableStateOf(false) }
    val currentOnFocus by rememberUpdatedState(onFocus)
    SideEffect {
        state.onFocus = {
            focused = true
            currentOnFocus?.invoke(state)
        }
    }
    val shape = MaterialTheme.shapes.medium
    val edge = when {
        error != null -> palette.danger
        focused -> palette.accent
        else -> null
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape)
                .background(panelColors().card)
                .then(if (edge != null) Modifier.border(1.dp, edge.toComposeColor(), shape) else Modifier)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.weight(1f).height(48.dp).clipToBounds(),
                contentAlignment = Alignment.CenterStart,
            ) {
                AndroidView(
                    factory = { context -> MathLiveMathFieldWebView(context, state) },
                    modifier = Modifier.fillMaxSize(),
                    update = { view ->
                        view.bind(state)
                        view.setMathColors(palette.text.toComposeColor().toArgb(), palette.accent.toComposeColor().toArgb())
                    },
                    onRelease = { it.release() },
                )
                if (state.value.text.isEmpty() && placeholder != null) {
                    Text(placeholder, color = palette.textDim.toComposeColor(), fontSize = 22.sp, maxLines = 1)
                }
            }
            if (result != null) {
                Text("= ${formatMathValue(result)}", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.text.toComposeColor(), maxLines = 1)
                if (onCopy != null) PanelChip("Copy", onClick = onCopy)
            }
        }
        if (error != null) {
            Text(error, modifier = Modifier.padding(start = 12.dp), color = palette.danger.toComposeColor(), fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun rememberMathInputState(text: String, onTextChange: (String) -> Unit): MathInputState {
    val state = remember { MathInputState(text) }
    SideEffect { state.onTextChange = onTextChange }
    LaunchedEffect(text) { state.sync(text) }
    return state
}

/** −/+ control for one axis' pixels-per-unit; null means auto-fit, tap the value to reset. */
@Composable
private fun GraphUnitStepper(
    label: String,
    value: Float?,
    auto: Float,
    onChange: (Float?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    fun step(factor: Float) {
        val base = (value ?: auto).coerceIn(0.5f, 2000f)
        onChange((base * factor).coerceIn(0.5f, 2000f))
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("$label:", color = palette.textDim.toComposeColor(), fontSize = 12.sp)
        PanelChip("−", onClick = { step(1f / 1.5f) })
        Text(
            value?.let { formatUnitPx(it) } ?: "auto",
            color = palette.text.toComposeColor(),
            fontSize = 13.sp,
            maxLines = 1,
            modifier = Modifier.weight(1f).clickable { onChange(null) },
        )
        PanelChip("+", onClick = { step(1.5f) })
    }
}

private fun formatUnitPx(value: Float): String =
    if (value >= 100f) value.toInt().toString() else String.format(Locale.US, "%.1f", value).trimEnd('0').trimEnd('.')

@Composable
private fun FunctionPlotPreview(
    plot: FunctionPlot,
    axisColor: Rgba,
    xUnitSvg: Float?,
    yUnitSvg: Float?,
    traceX: Double?,
    onTraceXChange: (Double) -> Unit,
    onGraphSvg: (String) -> Unit,
) {
    val spec = remember(plot, axisColor, xUnitSvg, yUnitSvg) {
        functionPlotSpec(plot, axisColor, xUnitSvg, yUnitSvg)
    }
    val domain = remember(plot, xUnitSvg, yUnitSvg) { functionPlotDomain(plot, xUnitSvg, yUnitSvg) }
    val currentSpec by rememberUpdatedState(spec)
    val currentOnGraphSvg by rememberUpdatedState(onGraphSvg)
    val currentOnTraceXChange by rememberUpdatedState(onTraceXChange)

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val previewHeight = minOf(maxWidth * (GRAPH_EXPORT_HEIGHT / GRAPH_EXPORT_WIDTH), 190.dp)
        Box(Modifier.fillMaxWidth().height(previewHeight)) {
            AndroidView(
                factory = { context ->
                    FunctionPlotWebView(context) { key, svg ->
                        if (key == currentSpec) currentOnGraphSvg(svg)
                    }.apply {
                        loadUrl("file:///android_asset/function-plot/graph.html")
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = { it.render(spec) },
                onRelease = { it.release() },
            )
            Canvas(
                Modifier.fillMaxSize().pointerInput(domain) {
                    val canvasWidth = size.width.toFloat()
                    val canvasHeight = size.height.toFloat()
                    detectTapGestures { point ->
                        val left = canvasWidth * 24f / GRAPH_EXPORT_WIDTH
                        val right = canvasWidth * (GRAPH_EXPORT_WIDTH - 24f) / GRAPH_EXPORT_WIDTH
                        val top = canvasHeight * 20f / GRAPH_EXPORT_HEIGHT
                        val bottom = canvasHeight * (GRAPH_EXPORT_HEIGHT - 20f) / GRAPH_EXPORT_HEIGHT
                        if (point.x in left..right && point.y in top..bottom && right > left) {
                            val fraction = ((point.x - left) / (right - left)).toDouble()
                            currentOnTraceXChange(domain.minX + fraction * (domain.maxX - domain.minX))
                        }
                    }
                },
            ) {
                val x = traceX?.takeIf { it in domain.minX..domain.maxX } ?: return@Canvas
                val left = size.width * 24f / GRAPH_EXPORT_WIDTH
                val right = size.width * (GRAPH_EXPORT_WIDTH - 24f) / GRAPH_EXPORT_WIDTH
                val top = size.height * 20f / GRAPH_EXPORT_HEIGHT
                val bottom = size.height * (GRAPH_EXPORT_HEIGHT - 20f) / GRAPH_EXPORT_HEIGHT
                val xFraction = ((x - domain.minX) / (domain.maxX - domain.minX)).toFloat()
                val xPixel = left + xFraction * (right - left)
                drawLine(axisColor.toComposeColor().copy(alpha = 0.65f), Offset(xPixel, top), Offset(xPixel, bottom), strokeWidth = 1.dp.toPx())
                plot.curves.forEach { curve ->
                    val y = runCatching { curve.expression.evaluate(x) }.getOrNull()
                        ?.takeIf { it.isFinite() && it in domain.minY..domain.maxY } ?: return@forEach
                    val yFraction = ((y - domain.minY) / (domain.maxY - domain.minY)).toFloat()
                    val point = Offset(xPixel, bottom - yFraction * (bottom - top))
                    drawCircle(curve.color.toComposeColor(), radius = 5.dp.toPx(), center = point)
                    drawCircle(Color.White, radius = 2.dp.toPx(), center = point)
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private class FunctionPlotWebView(
    context: Context,
    private val onGraphSvg: (String, String) -> Unit,
) : WebView(context) {
    private var pageReady = false
    private var latestSpec: String? = null

    init {
        setBackgroundColor(AndroidColor.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        settings.javaScriptEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = false
        settings.blockNetworkLoads = true
        addJavascriptInterface(GraphBridge(), "NativeGraph")
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                pageReady = true
                latestSpec?.let(::renderNow)
            }

            override fun onReceivedError(view: WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) android.util.Log.e("FunctionPlot", "Web resource error: ${error.description}")
            }
        }
    }

    fun render(spec: String) {
        if (latestSpec == spec) return
        latestSpec = spec
        if (pageReady) renderNow(spec)
    }

    private fun renderNow(spec: String) {
        val quotedSpec = JSONObject.quote(spec)
        evaluateJavascript("window.renderGraph($quotedSpec); window.exportGraphSvg()") { result ->
            val svg = runCatching { JSONTokener(result ?: "null").nextValue() as? String }.getOrNull()
            if (svg.isNullOrBlank()) {
                post { android.util.Log.e("FunctionPlot", "Rendered graph did not return an SVG") }
            } else {
                post {
                    if (latestSpec == spec) onGraphSvg(spec, svg)
                }
            }
        }
    }

    fun release() {
        stopLoading()
        removeJavascriptInterface("NativeGraph")
        loadUrl("about:blank")
        destroy()
    }

    private inner class GraphBridge {
        @JavascriptInterface
        fun onError(spec: String, message: String) {
            android.util.Log.e("FunctionPlot", "Could not render graph ($spec): $message")
        }
    }
}

private fun functionPlotSpec(plot: FunctionPlot, axisColor: Rgba, xUnitSvg: Float?, yUnitSvg: Float?): String {
    val domain = functionPlotDomain(plot, xUnitSvg, yUnitSvg)
    val xMin = domain.minX
    val xMax = domain.maxX
    val yMin = domain.minY
    val yMax = domain.maxY
    val functions = JSONArray().apply {
        plot.curves.forEach { curve ->
            val function = JSONObject()
                .put("label", curve.label)
                .put("color", curve.color.svgHex())
            if (requiresNativeFunctionPlotSampling(curve.expression.source)) {
                // Keep graph semantics aligned with the calculator for functions and
                // constants the bundled plotter does not implement (and for its
                // integer-only factorial operator). Dense exp-trig curves stay on the
                // plotter's adaptive path so sin(e^x) retains its rapid oscillations.
                val segments = JSONArray()
                sampleFunction(curve.expression, xMin, xMax, yMin, yMax, samples = 2000).forEach { segment ->
                    segments.put(JSONArray().apply {
                        segment.forEach { point -> put(JSONArray().put(point.x).put(point.y)) }
                    })
                }
                function.put("segments", segments)
            } else {
                function.put("expression", graphPlotExpression(curve.expression.source))
            }
            put(function)
        }
    }
    val asymptotes = JSONArray().apply {
        // Keep every pole for per-function path splitting; x = 0 is represented by
        // the y-axis, while non-axis poles get only a quiet guide line.
        plot.asymptotes.forEach { pole ->
            put(JSONObject().put("function", pole.functionLabel).put("x", pole.x))
        }
    }
    return JSONObject()
        .put("axisColor", axisColor.svgHex())
        .put("xDomain", JSONArray().put(xMin).put(xMax))
        .put("yDomain", JSONArray().put(yMin).put(yMax))
        .put("functions", functions)
        .put("asymptotes", asymptotes)
        .toString()
}

private fun functionPlotDomain(plot: FunctionPlot, xUnitSvg: Float?, yUnitSvg: Float?): PlotDomain {
    val plotWidth = GRAPH_EXPORT_WIDTH - 48f
    val plotHeight = GRAPH_EXPORT_HEIGHT - 40f
    val defaultXUnit = plotWidth / (plot.maxX - plot.minX).toFloat()
    val defaultYUnit = plotHeight / (plot.maxY - plot.minY).toFloat()
    val xRange = plotWidth / (xUnitSvg ?: defaultXUnit)
    val yRange = plotHeight / (yUnitSvg ?: defaultYUnit)
    val centerX = (plot.minX + plot.maxX) / 2.0
    val centerY = (plot.minY + plot.maxY) / 2.0
    return PlotDomain(centerX - xRange / 2.0, centerX + xRange / 2.0, centerY - yRange / 2.0, centerY + yRange / 2.0)
}

internal fun graphPlotExpression(source: String): String {
    val translated = buildString(source.length + 8) {
        source.forEach { char ->
            append(when (char) {
                '×' -> '*'
                '÷' -> '/'
                '−' -> '-'
                'π' -> "pi"
                '²' -> "^2"
                '³' -> "^3"
                else -> char.toString()
            })
        }
    }.replace(Regex("\\bln\\s*\\("), "log(")
        .replace(Regex("\\be\\s*\\^\\s*\\(\\s*([^()]*)\\s*\\)")) { match ->
            "exp(${match.groupValues[1]})"
        }
        .replace(Regex("\\be\\s*\\^\\s*([A-Za-z0-9_.]+)")) { match ->
            "exp(${match.groupValues[1]})"
        }
        .replace(Regex("\\be\\b"), "exp(1)")
    // The expression parser accepts an unfinished final group while the user is
    // editing. Close those groups for function-plot's stricter parser too.
    val balance = translated.fold(0) { depth, char ->
        when (char) {
            '(' -> depth + 1
            ')' -> depth - 1
            else -> depth
        }
    }
    return translated + ")".repeat(balance.coerceAtLeast(0))
}

internal fun requiresNativeFunctionPlotSampling(source: String): Boolean =
    '!' in source || Regex(
        "(?i)(?<![A-Za-z0-9_])(?:sec|csc|cot|arcsin|arccos|arctan|root|nroot)(?=\\s*\\()|(?<![A-Za-z0-9_])tau(?![A-Za-z0-9_])",
    ).containsMatchIn(source)

private fun Rgba.svgHex(): String = String.format(Locale.US, "#%02X%02X%02X", r, g, b)

private fun createPlot(functions: List<ParsedFunction>): FunctionPlot? {
    if (functions.isEmpty()) return null
    val xExtent = graphXExtent(functions)
    val minX = -xExtent
    val maxX = xExtent
    val scanSamples = 1200
    val values = functions.flatMap { function ->
        (0..scanSamples).mapNotNull { i ->
            val x = minX + (maxX - minX) * i / scanSamples
            runCatching { function.expression.evaluate(x) }.getOrNull()?.takeIf { it.isFinite() && abs(it) < 1e12 }
        }
    }.sorted()
    if (values.isEmpty()) return null

    // Window selection: outer percentiles alone let pole spikes (1/x, tan, the gamma
    // poles in x!) stretch the range until the real curve flattens into a strip. When
    // the 2–98% spread is much wider than the central 10–90% spread, the extremes are
    // spikes rather than signal — frame the central band instead so asymptotes clip
    // at the edge instead of shrinking everything else.
    fun pct(p: Double) = values[((values.size - 1) * p).toInt().coerceIn(values.indices)]
    val p2 = pct(0.02); val p10 = pct(0.10); val p90 = pct(0.90); val p98 = pct(0.98)
    val heavyTails = (p98 - p2) > 4.0 * (p90 - p10) && p90 > p10
    val (low, high) = if (heavyTails) p10 to p90 else p2 to p98
    val yDomain = graphYDomain(low, high)
    var minY = yDomain.first
    var maxY = yDomain.second
    val divergenceThreshold = maxOf((maxY - minY) * 0.12, maxOf(abs(minY), abs(maxY)) * 0.03, 1e-12)
    val asymptotes = functions.flatMap { function ->
        findVerticalAsymptotes(function.expression, minX, maxX, minY, maxY, scanSamples)
            .map { x ->
                fun divergingSign(direction: Double): Int? {
                    val deltas = doubleArrayOf(
                        (maxX - minX) / scanSamples * 0.5,
                        (maxX - minX) / scanSamples * 0.25,
                        (maxX - minX) / scanSamples * 0.125,
                        (maxX - minX) / scanSamples * 0.0625,
                    )
                    val samples = deltas.map { delta ->
                        runCatching { function.expression.evaluate(x + direction * delta) }
                            .getOrNull()?.takeIf { it.isFinite() && abs(it) < 1e12 }
                    }
                    var growingSteps = 0
                    for (i in 1 until samples.size) {
                        val farther = samples[i - 1]?.let(::abs)
                        val nearer = samples[i]?.let(::abs)
                        if (farther != null && nearer != null && nearer > farther * 1.05) growingSteps++
                    }
                    val finite = samples.filterNotNull()
                    val first = finite.firstOrNull() ?: return null
                    val last = finite.last()
                    if (growingSteps < 2 || abs(last) <= divergenceThreshold || abs(last) <= abs(first) * 1.2) return null
                    return if (last < 0.0) -1 else 1
                }
                val sideSigns = listOf(divergingSign(-1.0), divergingSign(1.0))
                PlotAsymptote(function.label, x, sideSigns.any { it == -1 }, sideSigns.any { it == 1 })
            }
    }.distinctBy { it.functionLabel to round(it.x * 100.0).toInt() }
    if (asymptotes.isNotEmpty()) {
        // Extend only toward infinities the function actually approaches. A one-sided
        // pole such as x! at -1 must not waste half of the vertical range below zero.
        val goesDown = asymptotes.any { it.extendsDown }
        val goesUp = asymptotes.any { it.extendsUp }
        val shoulder = maxOf(abs(p10), abs(p90), (p90 - p10) / 2.0, 1e-6) * if (goesDown && goesUp) 8.0 else 4.0
        if (goesDown) minY = minOf(minY, -shoulder)
        if (goesUp) maxY = maxOf(maxY, shoulder)
    }
    val safeMinY = if (minY == maxY) minY - 1.0 else minY
    val safeMaxY = if (minY == maxY) maxY + 1.0 else maxY
    val curves = functions.map { function -> PlotCurve(function.label, function.expression, function.color) }
    return curves.takeIf { it.isNotEmpty() }?.let { FunctionPlot(minX, maxX, safeMinY, safeMaxY, it, asymptotes) }
}

/** Fit the useful curve range while keeping both zero axes visibly inside the plot. */
internal fun graphYDomain(lowValue: Double, highValue: Double): Pair<Double, Double> {
    var low = lowValue
    var high = highValue
    if (high - low < 1e-12) {
        val padding = if (abs(high) < 1e-9) 1.0 else abs(high) * 0.15
        low -= padding
        high += padding
    } else {
        val padding = (high - low) * 0.08
        low -= padding
        high += padding
    }

    // Keep an axis margin even when every sampled value is on one side of zero.
    // This avoids drawing x=0 right on the graph's edge for constants like y = 2.
    val axisMargin = maxOf((high - low) * 0.18, maxOf(abs(low), abs(high)) * 0.18)
    return minOf(low, -axisMargin) to maxOf(high, axisMargin)
}

/** Use ordinary numeric windows by default, with tighter views for fast growth and rapid oscillation. */
private fun graphXExtent(functions: List<ParsedFunction>): Double {
    val sources = functions.map { it.expression.source.lowercase(Locale.ROOT) }
    val rapidlyOscillating = sources.any { source ->
        Regex("\\b(sin|cos|tan)\\s*\\([^)]*(exp\\s*\\(|e\\s*\\^)").containsMatchIn(source)
    }
    if (rapidlyOscillating) return 2.0 * PI
    val fastGrowth = sources.any { source ->
        "!" in source || Regex("\\b(exp|sinh|cosh|tanh)\\s*\\(").containsMatchIn(source) ||
            Regex("\\be\\s*\\^").containsMatchIn(source)
    }
    return if (fastGrowth) 5.0 else GRAPH_DEFAULT_X_EXTENT
}

private fun functionColor(index: Int, accent: Rgba): Rgba = when (index % 5) {
    0 -> accent
    1 -> Rgba(44, 112, 198)
    2 -> Rgba(202, 67, 93)
    3 -> Rgba(24, 135, 110)
    else -> Rgba(157, 97, 24)
}

private fun functionLabel(index: Int): String = listOf("f(x)", "g(x)", "h(x)", "p(x)", "q(x)").getOrElse(index.coerceAtLeast(0)) { "r(x)" }

private fun LimitApproach.label(): String = limitApproaches.first { it.first == this }.second

private fun formatLimitEstimate(estimate: LimitEstimate): String = when (estimate.kind) {
    LimitKind.FINITE -> "≈ ${formatMathValue(estimate.value ?: Double.NaN)}"
    LimitKind.POSITIVE_INFINITY -> "+∞"
    LimitKind.NEGATIVE_INFINITY -> "−∞"
    LimitKind.DOES_NOT_EXIST -> "Does not exist"
    LimitKind.INCONCLUSIVE -> "Could not estimate"
}

internal fun formatMathValue(value: Double): String = when {
    value.isNaN() -> "Undefined"
    value == Double.POSITIVE_INFINITY -> "+∞"
    value == Double.NEGATIVE_INFINITY -> "−∞"
    !value.isFinite() -> "Undefined"
    else -> {
        val rounded = BigDecimal.valueOf(value).round(MathContext(10)).stripTrailingZeros()
        val exponent = rounded.precision() - rounded.scale() - 1
        if (exponent >= 10 || exponent <= -7) {
            "${rounded.movePointLeft(exponent).stripTrailingZeros().toPlainString()}E$exponent"
        } else rounded.toPlainString()
    }
}

private fun Double.fmt(): String = String.format(Locale.US, "%.3f", this).trimEnd('0').trimEnd('.').ifEmpty { "0" }
