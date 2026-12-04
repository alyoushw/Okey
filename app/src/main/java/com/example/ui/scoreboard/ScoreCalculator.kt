package com.example.ui.scoreboard

/**
 * Tiny adding-machine used while entering a round's points.
 * The expression is kept as plain ASCII, e.g. "7+11+13-5" or "-20".
 */
object ScoreCalculator {
    private const val MAX_NUMBER_DIGITS = 4
    private const val MAX_LENGTH = 60

    fun evaluate(expression: String): Int {
        var total = 0L
        var sign = 1
        val number = StringBuilder()
        fun flush() {
            if (number.isNotEmpty()) total += sign * number.toString().toLong()
            number.clear()
        }
        for (c in expression) {
            when {
                c.isDigit() -> number.append(c)
                c == '+' -> { flush(); sign = 1 }
                c == '-' -> { flush(); sign = -1 }
            }
        }
        flush()
        return total.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }

    /** True when the expression has more than one number (worth showing "= total"). */
    fun hasOperation(expression: String): Boolean =
        expression.drop(1).any { it == '+' || it == '-' }

    fun press(expression: String, key: String): String = when (key) {
        "C" -> "0"
        "=" -> evaluate(expression).toString()
        "BACK" -> {
            val next = expression.dropLast(1)
            if (next.isEmpty() || next == "-") "0" else next
        }
        "+", "-" -> pressOperator(expression, key[0])
        else -> pressDigit(expression, key)
    }

    private fun pressOperator(expression: String, op: Char): String {
        if (expression == "0" || expression.isEmpty()) return if (op == '-') "-" else "0"
        if (expression == "-") return if (op == '-') "-" else "0"
        if (expression.length >= MAX_LENGTH) return expression
        val last = expression.last()
        return if (last == '+' || last == '-') expression.dropLast(1) + op else expression + op
    }

    private fun pressDigit(expression: String, digit: String): String {
        if (expression == "0" || expression.isEmpty()) return digit
        if (expression.length >= MAX_LENGTH) return expression
        val currentNumber = expression.takeLastWhile { it.isDigit() }
        if (currentNumber == "0") return expression.dropLast(1) + digit
        if (currentNumber.length >= MAX_NUMBER_DIGITS) return expression
        return expression + digit
    }

    /** Pretty form for the screen: "7 + 11 − 5". */
    fun display(expression: String): String {
        val sb = StringBuilder()
        expression.forEachIndexed { i, c ->
            when {
                c == '-' && i == 0 -> sb.append('−')
                c == '+' -> sb.append(" + ")
                c == '-' -> sb.append(" − ")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }
}
