package com.xnotes.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MathInputStateTest {
    @Test
    fun scientificFunctionsWrapSelectedExpressions() {
        val state = MathInputState("x+1")
        state.value = TextFieldValue("x+1", TextRange(0, 3))

        state.insert("sin(")

        assertEquals("sin(x+1)", state.value.text)
        assertEquals(7, state.value.selection.end)
    }

    @Test
    fun rootsFractionsAndPowersKeepASelectedOperand() {
        val root = MathInputState("x+1")
        root.value = TextFieldValue("x+1", TextRange(0, 3))
        root.insertTemplate("sqrt(", ")")
        assertEquals("sqrt(x+1)", root.value.text)
        assertEquals(8, root.value.selection.end)

        val fraction = MathInputState("x+1")
        fraction.value = TextFieldValue("x+1", TextRange(0, 3))
        fraction.insertTemplate("(", ")/()")
        assertEquals("(x+1)/()", fraction.value.text)
        assertEquals(fraction.value.text.length - 1, fraction.value.selection.end)

        val power = MathInputState("x+1")
        power.value = TextFieldValue("x+1", TextRange(0, 3))
        power.applyPower(2)
        assertEquals("(x+1)^2", power.value.text)

        val generalPower = MathInputState("")
        generalPower.insertPowerTemplate()
        assertEquals("()^()", generalPower.value.text)
        assertEquals(1, generalPower.value.selection.end)
        generalPower.insert("2")
        generalPower.moveToNextSlot()
        generalPower.insert("3")
        assertEquals(8.0, com.xnotes.core.math.FunctionExpression.parse(generalPower.value.text).evaluate(), 1e-12)

        val selectedAtom = MathInputState("x")
        selectedAtom.value = TextFieldValue("x", TextRange(0, 1))
        selectedAtom.insertPowerTemplate()
        assertEquals("x^()", selectedAtom.value.text)

        val selectedPower = MathInputState("x+1")
        selectedPower.value = TextFieldValue("x+1", TextRange(0, 3))
        selectedPower.insertPowerTemplate()
        assertEquals("(x+1)^()", selectedPower.value.text)
        assertEquals(selectedPower.value.text.length - 1, selectedPower.value.selection.end)
    }

    @Test
    fun powersAvoidUnnecessaryParenthesesButKeepCompoundBasesGrouped() {
        val variable = MathInputState("x")
        variable.applyPower(2)
        assertEquals("x^2", variable.value.text)

        val call = MathInputState("sin(x)")
        call.applyPower(2)
        assertEquals("sin(x)^2", call.value.text)

        val lastFactor = MathInputState("x+1")
        lastFactor.applyPower(2)
        assertEquals("x+1^2", lastFactor.value.text)

        val selected = MathInputState("x+1")
        selected.value = TextFieldValue("x+1", TextRange(0, 3))
        selected.applyPower(2)
        assertEquals("(x+1)^2", selected.value.text)
    }

    @Test
    fun typingAtTheVisibleEndOfABareDenominatorKeepsFactorsUnderTheBar() {
        // After `1/2` the caret is at the denominator's right edge, so the next factor joins it.
        val denominatorEnd = MathInputState("")
        denominatorEnd.insert("1"); denominatorEnd.insert("/"); denominatorEnd.insert("2"); denominatorEnd.insert("x")
        assertEquals("1/(2x)", denominatorEnd.value.text)
        assertEquals(1.0 / 6.0, com.xnotes.core.math.FunctionExpression.parse(denominatorEnd.value.text).evaluate(x = 3.0), 1e-12)

        // An explicit multiplication key keeps the other common interpretation available.
        val outside = MathInputState("")
        outside.insert("1"); outside.insert("/"); outside.insert("5"); outside.insert("*"); outside.insert("x")
        assertEquals("1/5*x", outside.value.text)
        assertEquals(0.4, com.xnotes.core.math.FunctionExpression.parse(outside.value.text).evaluate(x = 2.0), 1e-12)

        // With the caret inside the bare denominator, x is wrapped in: 1/(5x).
        val inside = MathInputState("")
        inside.insert("1"); inside.insert("/"); inside.insert("5")
        inside.moveCursor(2)
        inside.insert("x")
        assertEquals("1/(5x)", inside.value.text)
        assertTrue(com.xnotes.core.math.FunctionExpression.parse(inside.value.text).evaluate().isInfinite())
    }

    @Test
    fun rightArrowExitsTerminalFractionAndPlacesFactorsBesideIt() {
        val variable = MathInputState("")
        variable.insert("1"); variable.insert("/"); variable.insert("2")
        variable.moveRight()
        assertEquals(MathCursorAffinity.OUTSIDE_FRACTION, variable.cursorAffinity)
        variable.insert("x")
        assertEquals("1/2×x", variable.value.text)
        assertEquals(1.5, com.xnotes.core.math.FunctionExpression.parse(variable.value.text).evaluate(x = 3.0), 1e-12)

        val number = MathInputState("")
        number.insert("1"); number.insert("/"); number.insert("2")
        number.moveRight()
        number.insert("3")
        assertEquals("1/2×3", number.value.text)
        assertEquals(1.5, com.xnotes.core.math.FunctionExpression.parse(number.value.text).evaluate(), 1e-12)

        // Left returns to the denominator row, where an implicit variable continues it.
        val backInside = MathInputState("")
        backInside.insert("1"); backInside.insert("/"); backInside.insert("2")
        backInside.moveRight()
        backInside.moveLeft()
        assertEquals(MathCursorAffinity.INNER, backInside.cursorAffinity)
        backInside.insert("x")
        assertEquals("1/(2x)", backInside.value.text)
    }

    @Test
    fun squareAndIndexedRootArrowsKeepTheirSlotsAndOuterStopsDistinct() {
        val squareRoot = MathInputState("")
        squareRoot.insertTemplate("sqrt(", ")")
        squareRoot.insert("8")
        squareRoot.insert("x")
        assertEquals("sqrt(8x)", squareRoot.value.text)

        val squareRootExit = MathInputState("")
        squareRootExit.insertTemplate("sqrt(", ")")
        squareRootExit.insert("8")
        squareRootExit.moveRight()
        assertEquals("sqrt(8)".length, squareRootExit.value.selection.end)
        squareRootExit.insert("x")
        assertEquals("sqrt(8)x", squareRootExit.value.text)

        val indexedRoot = MathInputState("")
        indexedRoot.insertTemplate("root(", ",)")
        indexedRoot.insert("3")
        indexedRoot.moveDown()
        indexedRoot.insert("8")
        assertEquals("root(3,8)", indexedRoot.value.text)
        indexedRoot.moveUp()
        indexedRoot.insert("2")
        assertEquals("root(32,8)", indexedRoot.value.text)

        val indexedRootExit = MathInputState("root(3,8)")
        indexedRootExit.moveCursor("root(3,8".length)
        indexedRootExit.moveRight()
        assertEquals("root(3,8)".length, indexedRootExit.value.selection.end)
        indexedRootExit.insert("x")
        assertEquals("root(3,8)x", indexedRootExit.value.text)
    }

    @Test
    fun fractionAndIndexedRootSlotsCanBeFilledInOrder() {
        val fraction = MathInputState("")
        fraction.insertTemplate("(", ")/()")
        fraction.insert("1")
        fraction.moveToNextSlot()
        fraction.insert("2")
        assertEquals(0.5, com.xnotes.core.math.FunctionExpression.parse(fraction.value.text).evaluate(), 1e-12)

        val afterNumber = MathInputState("")
        afterNumber.insert("8")
        afterNumber.insertTemplate("(", ")/()")
        assertEquals("8/()", afterNumber.value.text)
        afterNumber.insert("5")
        assertEquals(1.6, com.xnotes.core.math.FunctionExpression.parse(afterNumber.value.text).evaluate(), 1e-12)

        val root = MathInputState("")
        root.insertTemplate("root(", ",)")
        root.insert("3")
        root.moveToNextSlot()
        root.insert("8")
        assertEquals(2.0, com.xnotes.core.math.FunctionExpression.parse(root.value.text).evaluate(), 1e-12)
    }

    @Test
    fun nextSlotExitsABareFractionDenominator() {
        val bare = MathInputState("1/5+x")
        bare.moveCursor(2)
        bare.moveToNextSlot()
        assertEquals(3, bare.value.selection.end)

        val grouped = MathInputState("1/(5)+x")
        grouped.moveCursor(3)
        grouped.moveToNextSlot()
        assertEquals(5, grouped.value.selection.end)
    }

    @Test
    fun backspaceRemovesEmptyTemplatesAndReciprocalKeepsUnarySign() {
        val function = MathInputState("sin()")
        function.moveCursor(4)
        function.backspace()
        assertEquals("", function.value.text)

        val fraction = MathInputState("()/()")
        fraction.moveCursor(1)
        fraction.backspace()
        assertEquals("", fraction.value.text)

        val embeddedFraction = MathInputState("x+()/()")
        embeddedFraction.moveCursor(3)
        embeddedFraction.backspace()
        assertEquals("x+", embeddedFraction.value.text)

        val power = MathInputState("()^()")
        power.moveCursor(1)
        power.backspace()
        assertEquals("", power.value.text)

        val root = MathInputState("root(,)")
        root.moveCursor("root(".length)
        root.backspace()
        assertEquals("", root.value.text)

        val embeddedRoot = MathInputState("x+root(,)")
        embeddedRoot.moveCursor("x+root(".length)
        embeddedRoot.backspace()
        assertEquals("x+", embeddedRoot.value.text)

        val reciprocal = MathInputState("-x^2")
        reciprocal.reciprocal()
        assertEquals("1/(-x^2)", reciprocal.value.text)

        val closing = MathInputState("sin()")
        closing.moveCursor(4)
        closing.insert(")")
        assertEquals("sin()", closing.value.text)
        assertEquals(5, closing.value.selection.end)
    }

    @Test
    fun formattingUsesScientificNotationForExtremeMagnitudes() {
        assertEquals("1.23E12", formatMathValue(1.23e12))
        assertEquals("1E-8", formatMathValue(1e-8))
        assertEquals("12.5", formatMathValue(12.5))
    }

    @Test
    fun latexInputSizeMatchesComposeSizeAcrossDensityAndFontScale() {
        val density = Density(density = 3f, fontScale = 1.5f)
        val expectedPixels = with(density) { 24.sp.toPx() }
        val actualPixels = mathPreviewSizePt(24.sp, density) * (150.0 / 72.0)

        assertEquals(expectedPixels.toDouble(), actualPixels, 1e-5)
    }

    @Test
    fun cursorStopsStayInsideExpressionAndAtItsEnd() {
        val source = "sqrt(x^2)+1"
        val stops = mathCursorStops(source)

        assertTrue(stops.isNotEmpty())
        assertEquals(source.length, stops.last())
        assertTrue(stops.all { it in 0..source.length })
    }

    @Test
    fun completedStructuresKeepACursorStopAfterTheirClosingDelimiter() {
        listOf("1/(2)", "x^(2)", "sqrt(2)", "root(3,8)", "frac(1,2)", "sin(x)").forEach { source ->
            assertEquals(source, source.length, mathCursorStops(source).last())
        }
    }

    @Test
    fun rightArrowCanLeaveACompletedRoot() {
        val state = MathInputState("sqrt(2)")

        state.moveLeft()
        assertEquals("sqrt(2)".length - 1, state.value.selection.end)
        state.moveRight()
        assertEquals("sqrt(2)".length, state.value.selection.end)
    }

    @Test
    fun leftArrowReentersSquareAndIndexedRootBeforeTyping() {
        val squareRoot = MathInputState("sqrt(8)")
        squareRoot.moveCursor(squareRoot.value.text.length)
        squareRoot.moveLeft()
        assertEquals("sqrt(8)".length - 1, squareRoot.value.selection.end)
        squareRoot.insert("x")
        assertEquals("sqrt(8x)", squareRoot.value.text)

        val indexedRoot = MathInputState("root(3,8)")
        indexedRoot.moveCursor(indexedRoot.value.text.length)
        indexedRoot.moveLeft()
        assertEquals("root(3,8)".length - 1, indexedRoot.value.selection.end)
        indexedRoot.insert("x")
        assertEquals("root(3,8x)", indexedRoot.value.text)
    }

    @Test
    fun incompleteRootKeepsTypingInItsOpenRadicand() {
        val state = MathInputState("sqrt(2")
        state.moveRight()
        assertEquals(state.value.text.length, state.value.selection.end)
        state.insert("x")
        assertEquals("sqrt(2x", state.value.text)
    }

    @Test
    fun rootStopsStayInReadingOrderWhenNestedInPowersFractionsAndRoots() {
        listOf(
            "sqrt(2)^2",
            "1/sqrt(4)",
            "root(3,sqrt(64))",
            "sqrt(root(3,8)+x)",
        ).forEach { source ->
            val stops = mathCursorStops(source)
            assertTrue("$source should expose cursor stops", stops.isNotEmpty())
            assertEquals("$source should expose its visible end", source.length, stops.last())
            assertEquals("$source should not repeat cursor offsets", stops.size, stops.distinct().size)
            assertTrue("$source cursor stops should be ordered", stops.zipWithNext().all { (a, b) -> a < b })
        }
    }

    @Test
    fun horizontalArrowsVisitEveryEditableStopInBothDirections() {
        listOf("1/(23)", "x^(23)", "root(3,89)", "sin(23)").forEach { source ->
            val stops = mathCursorStops(source)
            val state = MathInputState(source)
            state.moveCursor(stops.first())

            stops.drop(1).forEach { expected ->
                state.moveRight()
                assertEquals("right through $source", expected, state.value.selection.end)
            }
            stops.dropLast(1).asReversed().forEach { expected ->
                state.moveLeft()
                assertEquals("left through $source", expected, state.value.selection.end)
            }
        }
    }

    @Test
    fun verticalCursorMovesBetweenRenderedRowsAndKeepsItsColumn() {
        val state = MathInputState("x^23+1")
        state.setCursorPositions(
            listOf(
                MathCursorStop(0, 4f, 20f, 40f),
                MathCursorStop(1, 16f, 20f, 40f),
                MathCursorStop(2, 15f, 4f, 18f),
                MathCursorStop(3, 22f, 4f, 18f),
                MathCursorStop(4, 28f, 20f, 40f),
                MathCursorStop(5, 38f, 20f, 40f),
            ),
        )
        state.moveCursor(1)

        state.moveUp()
        assertEquals(2, state.value.selection.end)
        state.moveDown()
        assertEquals(1, state.value.selection.end)
    }

    @Test
    fun verticalCursorSkipsStopsThatSpanMultipleRows() {
        val state = MathInputState("(1)/(2)")
        state.setCursorPositions(
            listOf(
                MathCursorStop(0, 30f, 0f, 20f),
                // The fraction bar's caret spans numerator through denominator;
                // its centre sits between the rows and must not be a target.
                MathCursorStop(3, 50f, -10f, 60f),
                MathCursorStop(6, 50f, 30f, 50f),
            ),
        )
        state.moveCursor(6)

        state.moveUp()
        assertEquals(0, state.value.selection.end)

        state.moveCursor(3)
        state.moveDown()
        assertEquals(6, state.value.selection.end)
    }

    @Test
    fun verticalCursorDoesNotMoveWhenThereIsNoRenderedRowInThatDirection() {
        val state = MathInputState("1+2")
        state.setCursorPositions(
            listOf(
                MathCursorStop(0, 4f, 10f, 30f),
                MathCursorStop(1, 14f, 10f, 30f),
                MathCursorStop(2, 24f, 10f, 30f),
                MathCursorStop(3, 34f, 10f, 30f),
            ),
        )
        state.moveCursor(2)

        state.moveUp()
        assertEquals(2, state.value.selection.end)
        state.moveDown()
        assertEquals(2, state.value.selection.end)
    }

    @Test
    fun verticalCursorUsesMathStructureWhenRenderedRowsOverlap() {
        val source = "root(3,8)"
        assertEquals(5..6, mathVerticalTargetRange(source, 8, up = true))
        assertEquals(7..8, mathVerticalTargetRange(source, 6, up = false))

        val state = MathInputState(source)
        state.setCursorPositions(
            listOf(
                MathCursorStop(5, 6f, 0f, 24f),
                MathCursorStop(6, 14f, 0f, 24f),
                MathCursorStop(7, 10f, 0f, 24f),
                MathCursorStop(8, 18f, 0f, 24f),
            ),
        )
        state.moveCursor(8)

        state.moveUp()
        assertEquals(6, state.value.selection.end)
        state.moveDown()
        assertEquals(8, state.value.selection.end)
    }

    @Test
    fun emptySlotsAreNotMistakenForMalformedExpressions() {
        assertTrue(mathHasOpenSlots("()^()"))
        assertTrue(mathHasOpenSlots("sqrt()"))
        assertTrue(mathHasOpenSlots("x+"))
        assertTrue(!mathHasOpenSlots("x+2"))
        assertTrue(!mathHasOpenSlots("sqrt(1,2)"))
    }
}
