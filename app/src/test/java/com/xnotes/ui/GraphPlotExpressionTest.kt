package com.xnotes.ui

import com.xnotes.core.math.FunctionExpression
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphPlotExpressionTest {
    @Test
    fun unfinishedGroupsAreClosedForTheGraphRenderer() {
        assertEquals("1/(x-1)", graphPlotExpression("1/(x-1"))
        assertEquals("sin(x)", graphPlotExpression("sin(x"))
    }

    @Test
    fun calculatorSymbolsAreTranslatedForTheGraphRenderer() {
        assertEquals("1/(x^2)", graphPlotExpression("1÷(x²)"))
        assertEquals("log(x)", graphPlotExpression("ln(x"))
        assertEquals("sin(exp(x))", graphPlotExpression("sin(e^x)"))
        assertEquals("sin(exp(x+1))", graphPlotExpression("sin(e^(x+1))"))
        assertEquals("exp(1)", graphPlotExpression("e"))
    }

    @Test
    fun unsupportedPlotterFunctionsUseTheCalculatorEvaluator() {
        listOf("x!", "sec(x)", "csc(x)", "cot(x)", "root(3,x)", "nroot(3,x)", "arcsin(x)", "arccos(x)", "arctan(x)", "tau+x")
            .forEach { assertEquals("$it must use native graph sampling", true, requiresNativeFunctionPlotSampling(it)) }
        listOf("sin(e^x)", "sqrt(x)", "log10(x)", "atan2(1,x)")
            .forEach { assertEquals("$it can use the adaptive plotter", false, requiresNativeFunctionPlotSampling(it)) }
    }

    @Test
    fun mathLiveAsciiStaysInTheCalculatorGrammar() {
        assertEquals("x^2+(1)/(x)", normalizeMathLiveAscii("x^2+(1)/(x)"))
        assertEquals("pi/2+tau", normalizeMathLiveAscii("π/2+τ"))
        assertEquals("root(3,x^2)", normalizeMathLiveAscii("root(3)(x^2)"))
        assertEquals("log2(x)", normalizeMathLiveAscii("log_{2}(x)"))
        assertEquals("sqrt()", normalizeMathLiveAscii("sqrt(?)"))
    }

    @Test
    fun positiveAndNegativeGraphsKeepBothZeroAxesInsideThePlot() {
        val (positiveMin, positiveMax) = graphYDomain(2.0, 2.0)
        assertTrue(positiveMin < 0.0)
        assertTrue(positiveMax > 2.0)
        assertTrue((-positiveMin / (positiveMax - positiveMin)) in 0.12..0.20)

        val (negativeMin, negativeMax) = graphYDomain(-2.0, -2.0)
        assertTrue(negativeMin < -2.0)
        assertTrue(negativeMax > 0.0)
        assertTrue((negativeMax / (negativeMax - negativeMin)) in 0.12..0.20)
    }

    @Test
    fun graphCrossingTheOriginKeepsItsBalancedRange() {
        val (minY, maxY) = graphYDomain(-1.0, 1.0)
        assertTrue(minY < 0.0 && maxY > 0.0)
        assertEquals(0.5, -minY / (maxY - minY), 1e-12)
    }

    @Test
    fun valueTableSamplesFivePointsAroundItsCenter() {
        val rows = functionValueRows(FunctionExpression.parse("x^2"), centerX = 1.0, step = 0.5)

        assertEquals(listOf(0.0, 0.5, 1.0, 1.5, 2.0), rows.map { it.x })
        assertEquals(listOf(0.0, 0.25, 1.0, 2.25, 4.0), rows.map { it.value })
    }

    @Test
    fun valueTableMarksOutOfDomainPointsUndefined() {
        val rows = functionValueRows(FunctionExpression.parse("sqrt(x)"), centerX = -1.0, step = 1.0)

        assertEquals(listOf(null, null, null, 0.0, 1.0), rows.map { it.value })
    }
}
