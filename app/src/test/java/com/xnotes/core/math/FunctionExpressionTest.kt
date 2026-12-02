package com.xnotes.core.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class FunctionExpressionTest {
    @Test
    fun reciprocalKeepsThePowerInTheDenominator() {
        val expression = FunctionExpression.parse("1/x^2")

        assertTrue(expression.usesX)
        assertEquals(0.25, expression.evaluate(x = 2.0), 1e-12)
        assertEquals(0.25, expression.evaluate(x = -2.0), 1e-12)
    }

    @Test
    fun numericExpressionsOnlyReportVariablesTheyActuallyUse() {
        assertTrue(!FunctionExpression.parse("1/2+sin(pi)").usesX)
        assertTrue(!FunctionExpression.parse("Ans+2").usesX)
        assertTrue(FunctionExpression.parse("1/(sqrt(x^2)+1)").usesX)
        assertTrue(FunctionExpression.parse("Ans+2").usesAnswer)
        assertTrue(!FunctionExpression.parse("2+3").usesAnswer)
    }

    @Test
    fun negativePowersAndIndexedRootsEvaluate() {
        assertEquals(0.25, FunctionExpression.parse("x^-2").evaluate(x = 2.0), 1e-12)
        assertEquals(2.0, FunctionExpression.parse("root(3, 8)").evaluate(), 1e-12)
        assertEquals(-2.0, FunctionExpression.parse("root(3, -8)").evaluate(), 1e-12)
    }

    @Test
    fun divisionDenominatorIsASingleFactorSoImplicitProductsStayOutside() {
        // Left-to-right school reading: 1/5x is (1/5)·x — the x sits outside the fraction.
        assertEquals(0.4, FunctionExpression.parse("1/5x").evaluate(x = 2.0), 1e-12)
        assertEquals(4.5, FunctionExpression.parse("x/2x").evaluate(x = 3.0), 1e-12)
        assertEquals(1.4, FunctionExpression.parse("1/5x+1").evaluate(x = 2.0), 1e-12)
        assertEquals(1.0, FunctionExpression.parse("6/2/3").evaluate(), 1e-12)
        assertEquals(3.5, FunctionExpression.parse("1/2+3").evaluate(), 1e-12)
        assertEquals(2.0, FunctionExpression.parse("1/2x^2").evaluate(x = 2.0), 1e-12)
    }

    @Test
    fun implicitMultiplicationAndScientificNotationAreAccepted() {
        assertEquals(12.0, FunctionExpression.parse("3(2+2)").evaluate(), 1e-12)
        assertEquals(2000.0, FunctionExpression.parse("2e3").evaluate(), 1e-12)
        assertEquals(0.001, FunctionExpression.parse("1E-3").evaluate(), 1e-12)
        assertEquals(2.0 * Math.E, FunctionExpression.parse("2e").evaluate(), 1e-12)
    }

    @Test
    fun powersUnarySignsAndParenthesesFollowScientificCalculatorPrecedence() {
        assertEquals(512.0, FunctionExpression.parse("2^3^2").evaluate(), 1e-12)
        assertEquals(-4.0, FunctionExpression.parse("-2^2").evaluate(), 1e-12)
        assertEquals(4.0, FunctionExpression.parse("(-2)^2").evaluate(), 1e-12)
        assertEquals(0.0625, FunctionExpression.parse("2^-2^2").evaluate(), 1e-12)
        assertEquals(6.0 * PI, FunctionExpression.parse("3(2pi)").evaluate(), 1e-12)
    }

    @Test
    fun trigonometricLogarithmicAndRootFunctionsRespectTheirModes() {
        assertEquals(1.0, FunctionExpression.parse("sin(pi/2)").evaluate(), 1e-12)
        assertEquals(kotlin.math.sin(1.0), FunctionExpression.parse("sin(e^x)").evaluate(x = 0.0), 1e-12)
        assertEquals(1.0, FunctionExpression.parse("sin(90)").evaluate(degrees = true), 1e-12)
        assertEquals(90.0, FunctionExpression.parse("asin(1)").evaluate(degrees = true), 1e-12)
        assertEquals(3.0, FunctionExpression.parse("log2(8)").evaluate(), 1e-12)
        assertEquals(1.0, FunctionExpression.parse("sec(0)").evaluate(), 1e-12)
        assertEquals(1.0, FunctionExpression.parse("csc(pi/2)").evaluate(), 1e-12)
        assertEquals(1.0, FunctionExpression.parse("cot(pi/4)").evaluate(), 1e-12)
        assertEquals(-2.0, FunctionExpression.parse("nroot(3,-8)").evaluate(), 1e-12)
        assertEquals(-2.0, FunctionExpression.parse("cbrt(-8)").evaluate(), 1e-12)
        assertEquals(PI / 2.0, FunctionExpression.parse("atan2(1,0)").evaluate(), 1e-12)
    }

    @Test
    fun decimalCommaSeparatesDigitsOnlyOutsideParentheses() {
        assertEquals(1.5, FunctionExpression.parse("1,5").evaluate(), 1e-12)
        assertEquals(2.5, FunctionExpression.parse("1,5+1").evaluate(), 1e-12)
        // Commas inside parentheses remain argument separators.
        assertEquals(Math.PI / 2.0, FunctionExpression.parse("atan2(1,0)").evaluate(), 1e-12)
    }

    @Test
    fun limitsHandleCancellationLargeConstantsAndDifferentOneSidedValues() {
        val removable = FunctionExpression.parse("(sqrt(1+x)-1)/x")
        val removableLimit = estimateLimit(removable, LimitApproach.BOTH)
        assertEquals(LimitKind.FINITE, removableLimit.kind)
        assertEquals(0.5, removableLimit.value!!, 1e-5)

        val largeConstant = estimateLimit(FunctionExpression.parse("1e12"), LimitApproach.RIGHT)
        assertEquals(LimitKind.FINITE, largeConstant.kind)
        assertEquals(1e12, largeConstant.value!!, 1.0)

        val jump = estimateLimit(FunctionExpression.parse("x/abs(x)"), LimitApproach.BOTH)
        assertEquals(LimitKind.DOES_NOT_EXIST, jump.kind)
    }

    @Test
    fun twoSidedLimitsAcceptContinuousFunctionsButKeepSmallJumpsDistinct() {
        val linear = estimateLimit(FunctionExpression.parse("x+1"), LimitApproach.BOTH)
        assertEquals(LimitKind.FINITE, linear.kind)
        assertEquals(1.0, linear.value!!, 1e-9)

        val shiftedSquare = estimateLimit(FunctionExpression.parse("x^2+3"), LimitApproach.BOTH, at = -2.0)
        assertEquals(LimitKind.FINITE, shiftedSquare.kind)
        assertEquals(7.0, shiftedSquare.value!!, 1e-7)

        val smallJump = estimateLimit(FunctionExpression.parse("1+0.0001*x/abs(x)"), LimitApproach.BOTH)
        assertEquals(LimitKind.DOES_NOT_EXIST, smallJump.kind)
    }

    @Test
    fun limitsRespectTheRequestedApproachPointAndDetectOscillation() {
        val pole = estimateLimit(FunctionExpression.parse("1/(x-2)"), LimitApproach.RIGHT, at = 2.0)
        assertEquals(LimitKind.POSITIVE_INFINITY, pole.kind)

        val oscillating = estimateLimit(FunctionExpression.parse("sin(1/x)"), LimitApproach.BOTH)
        assertEquals(LimitKind.DOES_NOT_EXIST, oscillating.kind)

        val zero = estimateLimit(FunctionExpression.parse("sqrt(x)"), LimitApproach.RIGHT)
        assertEquals(LimitKind.FINITE, zero.kind)
        assertEquals(0.0, zero.value!!, 0.0)
    }

    @Test
    fun invalidFunctionArityIsRejectedInsteadOfReturningNaN() {
        val error = runCatching { FunctionExpression.parse("atan2(1)") }.exceptionOrNull()
        assertTrue(error is MathExpressionException)
        assertTrue(runCatching { FunctionExpression.parse("sqrt(1,2)") }.exceptionOrNull() is MathExpressionException)
        assertTrue(runCatching { FunctionExpression.parse("1+@") }.exceptionOrNull() is MathExpressionException)
        assertTrue(FunctionExpression.parse("sqrt(-1)").evaluate().isNaN())
        assertTrue(runCatching { FunctionExpression.parse("171!").evaluate() }.exceptionOrNull() is MathExpressionException)
    }

    @Test
    fun graphSamplingKeepsCurvesAndBreaksAtDiscontinuities() {
        val reciprocal = sampleFunction(FunctionExpression.parse("1/x"), -1.0, 1.0, -10.0, 10.0, samples = 100)
        assertEquals(2, reciprocal.size)
        assertTrue(reciprocal[0].last().x < 0.0)
        assertTrue(reciprocal[1].first().x > 0.0)

        val squareRoot = sampleFunction(FunctionExpression.parse("sqrt(x)"), -1.0, 1.0, 0.0, 2.0, samples = 100)
        assertEquals(1, squareRoot.size)
        assertEquals(0.0, squareRoot.single().first().x, 1e-12)
        assertTrue(sampleFunction(FunctionExpression.parse("x"), 1.0, -1.0, -1.0, 1.0).isEmpty())
    }

    @Test
    fun verticalAsymptotesAreFoundWithoutMarkingFiniteOrOscillatingCurves() {
        val minX = -2.0 * PI
        val maxX = 2.0 * PI
        fun asymptotes(source: String, minY: Double = -5.0, maxY: Double = 5.0) =
            findVerticalAsymptotes(FunctionExpression.parse(source), minX, maxX, minY, maxY)

        assertTrue(asymptotes("1/x").any { abs(it) < 0.01 })
        assertTrue(asymptotes("1/x^2", minY = -1.0, maxY = 5.0).any { abs(it) < 0.01 })
        assertTrue(asymptotes("1/(x-2)").any { abs(it - 2.0) < 0.01 })

        val tangentPoles = asymptotes("tan(x)")
        listOf(-3.0 * PI / 2.0, -PI / 2.0, PI / 2.0, 3.0 * PI / 2.0).forEach { pole ->
            assertTrue("Missing tan asymptote at $pole from $tangentPoles", tangentPoles.any { abs(it - pole) < 0.02 })
        }

        assertTrue(asymptotes("ln(x)").any { abs(it) < 0.01 })
        assertTrue(asymptotes("sqrt(x)").isEmpty())
        assertTrue(asymptotes("asin(x)").isEmpty())
        assertTrue(asymptotes("sin(1/x)").isEmpty())
        assertTrue(asymptotes("1/(x^2+0.001)").isEmpty())
        assertTrue(asymptotes("1000000x").isEmpty())
    }

    @Test
    fun factorialExtendsToGammaSoXFactorialGraphs() {
        // Γ(x+1) continues n! to non-integers: 2.5! = Γ(3.5) ≈ 3.323.
        assertEquals(3.3233509704478426, FunctionExpression.parse("2.5!").evaluate(), 1e-9)
        assertEquals(1.772453850905516, FunctionExpression.parse("(-0.5)!").evaluate(), 1e-9)
        // Whole numbers still use the exact loop.
        assertEquals(120.0, FunctionExpression.parse("5!").evaluate(), 0.0)
        // x! is defined only for x > -1, so the curve is one clean branch there.
        val segments = sampleFunction(FunctionExpression.parse("x!"), -0.9, 4.0, -20.0, 120.0, samples = 400)
        assertEquals(1, segments.size)
        assertTrue(segments.sumOf { it.size } > 100)
        // At and below -1 factorial is undefined — samples there must be skipped, not graphed.
        assertTrue(runCatching { FunctionExpression.parse("x!").evaluate(-1.5) }.isFailure)
        assertTrue(runCatching { FunctionExpression.parse("x!").evaluate(-1.0) }.isFailure)
        // The graph window is ±2π — the branch for x > -1 must still produce points.
        val expr = FunctionExpression.parse("x!")
        val finite = (0..280).count { i ->
            val x = -2.0 * kotlin.math.PI + 4.0 * kotlin.math.PI * i / 280.0
            runCatching { expr.evaluate(x) }.getOrNull()?.let { it.isFinite() && kotlin.math.abs(it) < 1e9 } == true
        }
        assertTrue(finite > 50)
    }
}
