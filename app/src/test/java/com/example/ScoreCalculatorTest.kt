package com.example

import com.example.ui.scoreboard.ScoreCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreCalculatorTest {
    private fun type(vararg keys: String): String =
        keys.fold("0") { expr, key -> ScoreCalculator.press(expr, key) }

    @Test
    fun addsTiles() {
        val expr = type("7", "+", "1", "1", "+", "1", "3", "+", "5")
        assertEquals("7+11+13+5", expr)
        assertEquals(36, ScoreCalculator.evaluate(expr))
        assertTrue(ScoreCalculator.hasOperation(expr))
        assertEquals("7 + 11 + 13 + 5", ScoreCalculator.display(expr))
    }

    @Test
    fun negativeAndSubtraction() {
        val expr = type("-", "2", "0", "+", "5", "-", "3")
        assertEquals("-20+5-3", expr)
        assertEquals(-18, ScoreCalculator.evaluate(expr))
        assertFalse(ScoreCalculator.hasOperation("-20"))
    }

    @Test
    fun operatorReplacesOperatorAndTrailingIgnored() {
        assertEquals("7-", type("7", "+", "-"))
        assertEquals(7, ScoreCalculator.evaluate("7-"))
        assertEquals("0", type("+"))
    }

    @Test
    fun equalsBackspaceAndClear() {
        assertEquals("15", type("9", "+", "6", "="))
        assertEquals("9+", type("9", "+", "6", "BACK"))
        assertEquals("0", type("9", "BACK"))
        assertEquals("0", type("-", "BACK"))
        assertEquals("0", type("9", "+", "6", "C"))
    }
}
