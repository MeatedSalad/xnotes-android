package com.xnotes.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MathInputStateBackspaceTest {
    @Test
    fun backspaceAfterClosingBracketStepsInsteadOfDeletingItInvisibly() {
        val state = MathInputState("sin(x)")
        state.moveCursor(6)
        state.backspace()
        assertEquals("sin(x)", state.value.text)
        assertEquals(5, state.value.selection.end)
    }

    @Test
    fun backspaceRightAfterOpeningBracketOfNonEmptyCallStepsOutInsteadOfBreakingIt() {
        val state = MathInputState("sin(x)")
        state.moveCursor(4)
        state.backspace()
        assertEquals("sin(x)", state.value.text)
        assertEquals(3, state.value.selection.end)
    }

    @Test
    fun strayClosingBracketIsStillDeleted() {
        val state = MathInputState("2)")
        state.moveCursor(2)
        state.backspace()
        assertEquals("2", state.value.text)
    }
}
