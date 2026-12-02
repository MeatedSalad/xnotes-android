package com.xnotes.core.math

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

/** A small, local expression evaluator shared by the school calculator and function plotter. */
class MathExpressionException(message: String) : IllegalArgumentException(message)

class FunctionExpression private constructor(
    val source: String,
    private val root: Node,
) {
    /** True when this expression needs an x value before a numeric result can be shown. */
    val usesX: Boolean get() = root.containsVariable("x")

    /** True when this expression needs a stored calculator answer. */
    val usesAnswer: Boolean get() = root.containsVariable("ans")

    /** Evaluate at [x]. Angles use radians unless [degrees] is true. */
    fun evaluate(x: Double = 0.0, degrees: Boolean = false, answer: Double = Double.NaN): Double =
        root.eval(x, degrees, answer)

    companion object {
        fun parse(source: String): FunctionExpression {
            if (source.isBlank()) throw MathExpressionException("Enter an expression")
            val normalized = source.trim().normalizeSuperscriptPowers().normalizeDecimalCommas()
            val parser = Parser(normalized)
            return FunctionExpression(source.trim(), parser.parse())
        }
    }
}

/** Accepts copied or typed forms such as `x²` as the same power syntax as `x^2`. */
private fun String.normalizeSuperscriptPowers(): String = buildString(length + 4) {
    var inPower = false
    for (char in this@normalizeSuperscriptPowers) {
        val plain = when (char) {
            '⁰' -> '0'; '¹' -> '1'; '²' -> '2'; '³' -> '3'; '⁴' -> '4'
            '⁵' -> '5'; '⁶' -> '6'; '⁷' -> '7'; '⁸' -> '8'; '⁹' -> '9'
            '⁺' -> '+'; '⁻' -> '-'; else -> null
        }
        if (plain != null) {
            if (!inPower) append('^')
            append(plain)
            inPower = true
        } else {
            append(char)
            inPower = false
        }
    }
}

/** A comma between digits outside any parentheses is a decimal comma, not an argument separator. */
private fun String.normalizeDecimalCommas(): String {
    val out = StringBuilder(length)
    var depth = 0
    for (i in indices) {
        val c = this[i]
        if (c == ',' && depth == 0 && i > 0 && i + 1 < length &&
            this[i - 1].isDigit() && this[i + 1].isDigit()
        ) {
            out.append('.')
            continue
        }
        when (c) {
            '(' -> depth++
            ')' -> depth = (depth - 1).coerceAtLeast(0)
        }
        out.append(c)
    }
    return out.toString()
}

private sealed interface Node {
    fun eval(x: Double, degrees: Boolean, answer: Double): Double
}

private fun Node.containsVariable(name: String): Boolean = when (this) {
    is NumberNode -> false
    is VariableNode -> this.name == name
    is UnaryNode -> child.containsVariable(name)
    is BinaryNode -> left.containsVariable(name) || right.containsVariable(name)
    is CallNode -> args.any { it.containsVariable(name) }
}

private data class NumberNode(val value: Double) : Node {
    override fun eval(x: Double, degrees: Boolean, answer: Double) = value
}

private data class VariableNode(val name: String) : Node {
    override fun eval(x: Double, degrees: Boolean, answer: Double): Double = when (name) {
        "x" -> x
        "ans" -> answer
        else -> Double.NaN
    }
}

private data class UnaryNode(val operator: Char, val child: Node) : Node {
    override fun eval(x: Double, degrees: Boolean, answer: Double): Double {
        val value = child.eval(x, degrees, answer)
        return when (operator) {
            '-' -> -value
            '+' -> value
            '!' -> factorial(value)
            '%' -> value / 100.0
            else -> Double.NaN
        }
    }

    private fun factorial(value: Double): Double {
        if (!value.isFinite()) throw MathExpressionException("Factorial needs a finite number")
        // Factorial is only meaningful down to just above -1; below that the gamma
        // continuation oscillates between poles and reads as noise on a school graph.
        if (value <= -1.0 || value > 170.0) {
            throw MathExpressionException("Factorial needs a value above -1 up to 170")
        }
        // Whole numbers keep the exact loop; anything else in (-1, 170] uses the
        // gamma continuation Γ(value+1), which is what lets `x!` be graphed smoothly.
        if (value == floor(value)) {
            var out = 1.0
            for (n in 2..value.toInt()) out *= n
            return out
        }
        return gamma(value + 1.0)
    }
}

// Lanczos approximation (g=7, n=9), accurate to ~1e-10 — plenty for graphing and answers.
private val LANCZOS = doubleArrayOf(
    0.99999999999980993, 676.5203681218851, -1259.1392167224028,
    771.32342877765313, -176.61502916214059, 12.507343278686905,
    -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7,
)

private fun gamma(z: Double): Double {
    if (z < 0.5) {
        // Reflection: Γ(z)·Γ(1−z) = π / sin(πz). Poles land on non-positive integers.
        val reflected = PI / (sin(PI * z) * gamma(1.0 - z))
        return if (reflected.isFinite() && abs(reflected) < 1e308) reflected else Double.NaN
    }
    var x = LANCZOS[0]
    val shifted = z - 1.0
    for (i in 1 until LANCZOS.size) x += LANCZOS[i] / (shifted + i)
    val t = shifted + LANCZOS.size - 1.5
    return sqrt(2.0 * PI) * t.pow(shifted + 0.5) * exp(-t) * x
}

private data class BinaryNode(val operator: Char, val left: Node, val right: Node) : Node {
    override fun eval(x: Double, degrees: Boolean, answer: Double): Double {
        val a = left.eval(x, degrees, answer)
        val b = right.eval(x, degrees, answer)
        return when (operator) {
            '+' -> a + b
            '-' -> a - b
            '*' -> a * b
            '/' -> a / b
            '^' -> a.pow(b)
            else -> Double.NaN
        }
    }
}

private data class CallNode(val name: String, val args: List<Node>) : Node {
    override fun eval(x: Double, degrees: Boolean, answer: Double): Double {
        val values = args.map { it.eval(x, degrees, answer) }
        val a = values.firstOrNull() ?: Double.NaN
        val angle = if (degrees) Math.toRadians(a) else a
        return when (name) {
            "sin" -> sin(angle)
            "cos" -> cos(angle)
            "tan" -> tan(angle)
            "sec" -> 1.0 / cos(angle)
            "csc" -> 1.0 / sin(angle)
            "cot" -> 1.0 / tan(angle)
            "asin", "arcsin" -> angleResult(asin(a), degrees)
            "acos", "arccos" -> angleResult(acos(a), degrees)
            "atan", "arctan" -> angleResult(atan(a), degrees)
            "atan2" -> angleResult(atan2(values[0], values[1]), degrees)
            "sinh" -> sinh(a)
            "cosh" -> cosh(a)
            "tanh" -> tanh(a)
            "sqrt" -> sqrt(a)
            "cbrt" -> Math.cbrt(a)
            "abs" -> abs(a)
            "ln" -> ln(a)
            "log", "log10" -> log10(a)
            "log2" -> log2(a)
            "exp" -> exp(a)
            "floor" -> floor(a)
            "ceil" -> ceil(a)
            "round" -> round(a)
            "sign" -> sign(a)
            "min" -> values.minOrNull() ?: Double.NaN
            "max" -> values.maxOrNull() ?: Double.NaN
            "pow" -> values[0].pow(values[1])
            "root", "nroot" -> realRoot(values[0], values[1])
            else -> Double.NaN
        }
    }

    private fun realRoot(order: Double, radicand: Double): Double {
        if (!order.isFinite() || order == 0.0 || order != floor(order) || abs(order) > 1024.0) {
            throw MathExpressionException("Root index must be a non-zero whole number")
        }
        if (radicand < 0.0) {
            if (order.toLong() % 2L == 0L) return Double.NaN
            return -abs(radicand).pow(1.0 / order)
        }
        return radicand.pow(1.0 / order)
    }

    private fun angleResult(value: Double, degrees: Boolean) = if (degrees) Math.toDegrees(value) else value
}

private class Parser(private val source: String) {
    private enum class Kind { NUMBER, NAME, OP, LEFT, RIGHT, COMMA, END }
    private data class Token(val kind: Kind, val text: String, val offset: Int)

    private val tokens = tokenize(source)
    private var at = 0
    private val current: Token get() = tokens[at]

    fun parse(): Node {
        val result = expression()
        if (current.kind != Kind.END) fail("Unexpected '${current.text}'", current)
        return result
    }

    private fun expression(): Node {
        var node = product()
        while (current.kind == Kind.OP && (current.text == "+" || current.text == "-")) {
            val op = take().text.single()
            node = BinaryNode(op, node, product())
        }
        return node
    }

    private fun product(): Node {
        var node = unary()
        while (true) {
            if (current.kind == Kind.OP && (current.text == "*" || current.text == "/")) {
                val op = take().text.single()
                node = BinaryNode(op, node, unary())
            } else if (startsPrimary(current)) {
                // School shorthand: 2x, 3(x+1), and (x+1)(x-1).
                node = BinaryNode('*', node, unary())
            } else {
                return node
            }
        }
    }

    private fun unary(): Node = when {
        current.kind == Kind.OP && current.text == "+" -> { take(); unary() }
        current.kind == Kind.OP && current.text == "-" -> { take(); UnaryNode('-', unary()) }
        else -> power()
    }

    private fun power(): Node {
        var node = postfix()
        if (current.kind == Kind.OP && current.text == "^") {
            take()
            node = BinaryNode('^', node, unary())
        }
        return node
    }

    private fun postfix(): Node {
        var node = primary()
        while (current.kind == Kind.OP && (current.text == "!" || current.text == "%")) {
            node = UnaryNode(take().text.single(), node)
        }
        return node
    }

    private fun primary(): Node {
        val token = take()
        return when (token.kind) {
            Kind.NUMBER -> NumberNode(token.text.toDouble())
            Kind.LEFT -> expression().also {
                // An unclosed ( is treated as closed at the end, like school calculators.
                if (current.kind == Kind.RIGHT) take()
            }
            Kind.NAME -> {
                val name = token.text.lowercase()
                when (name) {
                    "pi", "π" -> NumberNode(PI)
                    "tau" -> NumberNode(2.0 * PI)
                    "e" -> NumberNode(Math.E)
                    "x", "ans" -> VariableNode(name)
                    else -> {
                        if (current.kind != Kind.LEFT) fail("Use $name(...) for a function", token)
                        take()
                        val args = mutableListOf<Node>()
                        if (current.kind != Kind.RIGHT) {
                            args += expression()
                            while (current.kind == Kind.COMMA) {
                                take()
                                args += expression()
                            }
                        }
                        if (current.kind == Kind.RIGHT) take()
                        validateCall(name, args.size, token)
                        CallNode(name, args)
                    }
                }
            }
            else -> fail("Expected a number, x, or function", token)
        }
    }

    private fun validateCall(name: String, count: Int, token: Token) {
        val valid = when (name) {
            "min", "max" -> count >= 2
            "atan2", "pow", "root", "nroot" -> count == 2
            "sin", "cos", "tan", "sec", "csc", "cot", "asin", "arcsin", "acos", "arccos", "atan", "arctan",
            "sinh", "cosh", "tanh", "sqrt", "cbrt", "abs", "ln", "log", "log10", "exp",
            "log2", "floor", "ceil", "round", "sign" -> count == 1
            else -> false
        }
        if (!valid) fail("Unknown function or wrong number of arguments: $name", token)
    }

    private fun startsPrimary(token: Token) = token.kind == Kind.NUMBER || token.kind == Kind.NAME || token.kind == Kind.LEFT

    private fun take(): Token = tokens[at++]

    private fun fail(message: String, token: Token): Nothing =
        throw MathExpressionException("$message at ${token.offset + 1}")

    private fun tokenize(input: String): List<Token> {
        val out = mutableListOf<Token>()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c.isWhitespace()) { i++; continue }
            val start = i
            when {
                c.isDigit() || c == '.' -> {
                    var seenDot = false
                    if (c == '.') seenDot = true
                    i++
                    while (i < input.length && (input[i].isDigit() || (input[i] == '.' && !seenDot))) {
                        if (input[i] == '.') seenDot = true
                        i++
                    }
                    if (i < input.length && (input[i] == 'e' || input[i] == 'E')) {
                        var end = i + 1
                        if (end < input.length && (input[end] == '+' || input[end] == '-')) end++
                        if (end < input.length && input[end].isDigit()) {
                            i = end + 1
                            while (i < input.length && input[i].isDigit()) i++
                        }
                    }
                    val raw = input.substring(start, i)
                    if (raw == ".") throw MathExpressionException("Expected digits at ${start + 1}")
                    out += Token(Kind.NUMBER, raw, start)
                }
                c.isLetter() || c == '_' || c == 'π' -> {
                    i++
                    while (i < input.length && (input[i].isLetterOrDigit() || input[i] == '_')) i++
                    val name = input.substring(start, i).lowercase()
                    out += Token(Kind.NAME, if (name == "π") "pi" else name, start)
                }
                c == '(' -> { out += Token(Kind.LEFT, "(", i); i++ }
                c == ')' -> { out += Token(Kind.RIGHT, ")", i); i++ }
                c == ',' -> { out += Token(Kind.COMMA, ",", i); i++ }
                c in "+-*/^!%" || c == '×' || c == '÷' || c == '−' -> {
                    val op = when (c) { '×' -> "*"; '÷' -> "/"; '−' -> "-"; else -> c.toString() }
                    out += Token(Kind.OP, op, i++)
                }
                else -> throw MathExpressionException("Unsupported character '$c' at ${i + 1}")
            }
        }
        out += Token(Kind.END, "end of expression", input.length)
        return out
    }
}

data class PlotPoint(val x: Double, val y: Double)

/** Screen-independent curve sampling. Discontinuities are returned as separate segments. */
fun sampleFunction(
    expression: FunctionExpression,
    minX: Double,
    maxX: Double,
    minY: Double,
    maxY: Double,
    degrees: Boolean = false,
    samples: Int = 600,
): List<List<PlotPoint>> {
    if (!minX.isFinite() || !maxX.isFinite() || !minY.isFinite() || !maxY.isFinite() || minX >= maxX || minY >= maxY) return emptyList()
    val count = samples.coerceIn(32, 2000)
    val segments = mutableListOf<List<PlotPoint>>()
    var segment = mutableListOf<PlotPoint>()
    var previous: PlotPoint? = null
    val jumpLimit = (maxY - minY) * 0.72
    fun flush() {
        if (segment.size >= 2) segments += segment.toList()
        segment = mutableListOf()
        previous = null
    }
    for (i in 0..count) {
        val x = minX + (maxX - minX) * i / count
        val y = runCatching { expression.evaluate(x, degrees) }.getOrNull()
        if (y == null || !y.isFinite() || y < minY || y > maxY) {
            flush()
            continue
        }
        val point = PlotPoint(x, y)
        if (previous != null && abs(point.y - previous!!.y) > jumpLimit) flush()
        segment += point
        previous = point
    }
    flush()
    return segments
}

/**
 * Finds visible vertical asymptotes by looking for clipped branches that diverge toward the
 * same x-coordinate. It also checks one-sided domain boundaries such as ln(x) at x = 0.
 * Smooth finite spikes and bounded oscillations are rejected by re-sampling closer to each
 * candidate before returning it.
 */
fun findVerticalAsymptotes(
    expression: FunctionExpression,
    minX: Double,
    maxX: Double,
    minY: Double,
    maxY: Double,
    samples: Int = 1200,
): List<Double> {
    if (!minX.isFinite() || !maxX.isFinite() || !minY.isFinite() || !maxY.isFinite() ||
        minX >= maxX || minY >= maxY
    ) return emptyList()

    val count = samples.coerceIn(64, 4000)
    val step = (maxX - minX) / count
    fun evaluate(x: Double): Double? = runCatching { expression.evaluate(x) }
        .getOrNull()
        ?.takeIf { it.isFinite() && abs(it) < 1e12 }

    val xs = DoubleArray(count + 1) { minX + (maxX - minX) * it / count }
    val ys = Array(count + 1) { index -> evaluate(xs[index]) }
    val inView = BooleanArray(count + 1) { index -> ys[index]?.let { it in minY..maxY } == true }
    val growthThreshold = maxOf((maxY - minY) * 0.12, maxOf(abs(minY), abs(maxY)) * 0.03, 1e-12)
    val candidates = mutableListOf<Double>()

    fun divergesToward(x: Double, direction: Double): Boolean {
        val deltas = doubleArrayOf(step * 0.5, step * 0.25, step * 0.125, step * 0.0625)
        val magnitudes = deltas.map { delta -> evaluate(x + direction * delta)?.let(::abs) }
        var increasingSteps = 0
        for (index in 1 until magnitudes.size) {
            val farther = magnitudes[index - 1]
            val nearer = magnitudes[index]
            if (nearer == null && farther != null && farther > growthThreshold) return true
            if (farther != null && nearer != null && nearer > farther * 1.05) increasingSteps++
        }
        val finiteMagnitudes = magnitudes.filterNotNull()
        val first = finiteMagnitudes.firstOrNull() ?: return false
        val last = finiteMagnitudes.lastOrNull() ?: return false
        return increasingSteps >= 2 && last > growthThreshold && last > first * 1.2
    }

    fun isAsymptote(x: Double): Boolean =
        x > minX + (maxX - minX) * 0.015 && x < maxX - (maxX - minX) * 0.015 &&
            (divergesToward(x, -1.0) || divergesToward(x, 1.0))

    fun addCandidate(x: Double) {
        if (x.isFinite() && isAsymptote(x)) candidates += x
    }

    // A vertical pole creates a gap in the part of the curve that fits inside the graph.
    // Interpolating 1/y is much more accurate for simple poles than taking the gap midpoint;
    // even-order poles stay on one side of the x-axis, so those use the midpoint instead.
    var index = 1
    while (index < count) {
        if (inView[index]) {
            index++
            continue
        }
        val gapStart = index
        while (index < count && !inView[index]) index++
        val gapEnd = index - 1
        val leftY = ys[gapStart - 1] ?: continue
        val rightY = ys[index] ?: continue
        val leftX = xs[gapStart - 1]
        val rightX = xs[index]
        val candidate = if ((leftY < 0.0) != (rightY < 0.0)) {
            val leftInverse = 1.0 / leftY
            val rightInverse = 1.0 / rightY
            val fraction = (-leftInverse / (rightInverse - leftInverse)).coerceIn(0.0, 1.0)
            leftX + (rightX - leftX) * fraction
        } else {
            (xs[gapStart] + xs[gapEnd]) / 2.0
        }
        addCandidate(candidate)
    }

    fun boundaryBetween(invalidX: Double, validX: Double, invalidOnLeft: Boolean): Double {
        var low = minOf(invalidX, validX)
        var high = maxOf(invalidX, validX)
        repeat(40) {
            val middle = (low + high) / 2.0
            val isValid = evaluate(middle) != null
            if (invalidOnLeft) {
                if (isValid) high = middle else low = middle
            } else {
                if (isValid) low = middle else high = middle
            }
        }
        return (low + high) / 2.0
    }

    fun hasBlowupTrend(values: List<Double?>): Boolean {
        val magnitudes = values.map { it?.let(::abs) }
        val finite = magnitudes.filterNotNull()
        if (finite.size < 5 || finite.first() <= growthThreshold || finite.first() <= finite.last() * 1.5) return false
        val decreasingAwayFromBoundary = magnitudes.zipWithNext().count { (near, far) ->
            near != null && far != null && near > far * 1.03
        }
        return decreasingAwayFromBoundary >= 3
    }

    // One-sided asymptotes can have a real-domain edge rather than a two-sided clipped gap.
    // Requiring a steeply growing tail excludes finite endpoints such as sqrt(0) and asin(1).
    val firstDefined = ys.indexOfFirst { it != null }
    if (firstDefined in 1..(count - 5)) {
        val tail = (firstDefined until firstDefined + 6).map { ys[it] }
        if (hasBlowupTrend(tail)) {
            addCandidate(boundaryBetween(xs[firstDefined - 1], xs[firstDefined], invalidOnLeft = true))
        }
    }
    val lastDefined = ys.indexOfLast { it != null }
    if (lastDefined in 5 until count) {
        val tail = (lastDefined downTo lastDefined - 5).map { ys[it] }
        if (hasBlowupTrend(tail)) {
            addCandidate(boundaryBetween(xs[lastDefined + 1], xs[lastDefined], invalidOnLeft = false))
        }
    }

    val dedupeDistance = maxOf(step * 2.0, (maxX - minX) * 1e-5)
    return candidates.sorted().fold(mutableListOf<Double>()) { unique, candidate ->
        if (unique.lastOrNull()?.let { abs(it - candidate) <= dedupeDistance } != true) unique += candidate
        unique
    }
}

enum class LimitApproach { LEFT, RIGHT, BOTH, POSITIVE_INFINITY, NEGATIVE_INFINITY }
enum class LimitKind { FINITE, POSITIVE_INFINITY, NEGATIVE_INFINITY, DOES_NOT_EXIST, INCONCLUSIVE }
data class LimitEstimate(val kind: LimitKind, val value: Double? = null)

/** Numeric limit estimate for classroom exploration; callers should present it as an estimate. */
fun estimateLimit(
    expression: FunctionExpression,
    approach: LimitApproach,
    at: Double = 0.0,
    degrees: Boolean = false,
): LimitEstimate {
    fun side(direction: Int): LimitEstimate {
        val stepScale = if (at == 0.0) 1.0 else abs(at)
        val values = (1..14).mapNotNull { power ->
            val step = stepScale * 10.0.pow(-power.toDouble())
            val x = at + direction * step
            if (x == at) return@mapNotNull null
            runCatching { expression.evaluate(x, degrees) }.getOrNull()?.takeIf { it.isFinite() }
        }
        return classify(values)
    }
    fun infinity(direction: Int): LimitEstimate {
        val values = (1..14).mapNotNull { power ->
            val x = direction * 10.0.pow(power.toDouble())
            runCatching { expression.evaluate(x, degrees) }.getOrNull()?.takeIf { it.isFinite() }
        }
        return classify(values)
    }
    return when (approach) {
        LimitApproach.LEFT -> side(-1)
        LimitApproach.RIGHT -> side(1)
        LimitApproach.POSITIVE_INFINITY -> infinity(1)
        LimitApproach.NEGATIVE_INFINITY -> infinity(-1)
        LimitApproach.BOTH -> combine(side(-1), side(1))
    }
}

private fun combine(left: LimitEstimate, right: LimitEstimate): LimitEstimate {
    if (left.kind == right.kind) {
        if (left.kind == LimitKind.FINITE && left.value != null && right.value != null) {
            val scale = max(abs(left.value), abs(right.value))
            // `classify` accepts a stable three-sample window at 1e-7 relative
            // precision. The left and right windows can therefore differ by a
            // few last-place digits even for an ordinary continuous function.
            // Compare them at a tighter-than-classification, but still numerical,
            // tolerance so x + 1 does not look discontinuous near zero.
            val tolerance = max(1e-9 * scale, 16.0 * max(Math.ulp(left.value), Math.ulp(right.value)))
            if (abs(left.value - right.value) <= tolerance) return LimitEstimate(LimitKind.FINITE, (left.value + right.value) / 2.0)
        } else if (left.kind != LimitKind.FINITE) return left
    }
    if (left.kind == LimitKind.INCONCLUSIVE || right.kind == LimitKind.INCONCLUSIVE) return LimitEstimate(LimitKind.INCONCLUSIVE)
    return LimitEstimate(LimitKind.DOES_NOT_EXIST)
}

private fun classify(values: List<Double>): LimitEstimate {
    if (values.size < 4) return LimitEstimate(LimitKind.INCONCLUSIVE)
    val tail = values.takeLast(7)
    val last = tail.last()
    val sameSign = tail.all { it > 0.0 } || tail.all { it < 0.0 }
    val magnitudesGrow = tail.zipWithNext().count { (a, b) -> abs(b) >= abs(a) * 0.82 } >= tail.size - 2
    val firstMagnitude = abs(tail.first()).coerceAtLeast(Double.MIN_VALUE)
    if (sameSign && magnitudesGrow && abs(last) > 1e8 && abs(last) / firstMagnitude > 10.0) {
        return LimitEstimate(if (last > 0.0) LimitKind.POSITIVE_INFINITY else LimitKind.NEGATIVE_INFINITY)
    }

    // A limit of zero often approaches geometrically and never forms a flat tail
    // (for example sqrt(x)). Recognize that decay separately from oscillation.
    val allScale = values.maxOf { abs(it) }.coerceAtLeast(Double.MIN_VALUE)
    val shrinking = tail.zipWithNext().count { (a, b) -> abs(b) <= abs(a) * 0.82 } >= tail.size - 2
    if (shrinking && abs(last) <= allScale * 1e-6) return LimitEstimate(LimitKind.FINITE, 0.0)

    // Look for a stable window instead of requiring the very smallest samples to
    // agree. Near a removable singularity, floating-point cancellation can make
    // the last few values noisy even though a preceding window clearly converges.
    val minimumWindow = 3
    for (end in values.lastIndex downTo minimumWindow - 1) {
        val window = values.subList(end - minimumWindow + 1, end + 1)
        val low = window.minOrNull() ?: continue
        val high = window.maxOrNull() ?: continue
        val center = window.average()
        val scale = max(abs(center), window.maxOf { abs(it) }).coerceAtLeast(Double.MIN_VALUE)
        val tolerance = max(scale * 1e-7, 16.0 * window.maxOf { Math.ulp(it) })
        if (high - low <= tolerance) return LimitEstimate(LimitKind.FINITE, center)
    }

    val differences = tail.zipWithNext { a, b -> b - a }
    val directionChanges = differences.zipWithNext().count { (a, b) -> a != 0.0 && b != 0.0 && (a < 0.0) != (b < 0.0) }
    val spread = (tail.maxOrNull() ?: last) - (tail.minOrNull() ?: last)
    val tailScale = tail.maxOf { abs(it) }.coerceAtLeast(Double.MIN_VALUE)
    if (directionChanges >= 2 && spread > tailScale * 1e-5) return LimitEstimate(LimitKind.DOES_NOT_EXIST)
    return LimitEstimate(LimitKind.INCONCLUSIVE)
}
