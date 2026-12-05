package app.wuos.calc

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * The calculator's sums, without Android (CalcTest): + − × ÷, brackets, « % »
 * (a hundredth of the number before it: « 200 + 10% » is 220, as on a shop's
 * calculator), the decimal comma. Exact decimals (0,1 + 0,2 is 0,3).
 */
object Calc {
    private val MC = MathContext(16, RoundingMode.HALF_EVEN)

    /** The result of [expr] written the French way (« 1 234,5 »), or null when it is not finished or makes no sense (÷ 0). */
    fun result(expr: String): String? = runCatching { show(Parser(expr).all()) }.getOrNull()

    /** [n] with a comma and a thin space every three digits, no trailing zeros. */
    fun show(n: BigDecimal): String {
        val plain = n.round(MC).stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }.toPlainString()
        val minus = plain.startsWith("-")
        val (whole, frac) = plain.removePrefix("-").split(".").let { it[0] to it.getOrNull(1) }
        val grouped = whole.reversed().chunked(3).joinToString(" ").reversed()
        return (if (minus) "-" else "") + grouped + (frac?.let { ",$it" } ?: "")
    }

    private class Parser(text: String) {
        private val s = text.replace(" ", "").replace(" ", "").replace(',', '.')
            .replace('×', '*').replace('÷', '/').replace('−', '-')
        private var i = 0

        fun all(): BigDecimal = sum().also { require(i == s.length) }

        private fun sum(): BigDecimal {
            var v = product()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) {
                val plus = s[i++] == '+'
                val start = i
                var r = product()
                // « a + b% »: b percent of a.
                if (percentEnded(start)) r = v.multiply(r, MC)
                v = if (plus) v.add(r, MC) else v.subtract(r, MC)
            }
            return v
        }

        private var lastPercent = -1
        private fun percentEnded(start: Int) = lastPercent == i && lastPercent > start

        private fun product(): BigDecimal {
            var v = unary()
            while (i < s.length && (s[i] == '*' || s[i] == '/')) {
                val times = s[i++] == '*'
                val r = unary()
                v = if (times) v.multiply(r, MC) else v.divide(r.also { require(it.signum() != 0) }, MC)
            }
            return v
        }

        private fun unary(): BigDecimal = if (i < s.length && s[i] == '-') { i++; unary().negate() } else postfix()

        private fun postfix(): BigDecimal {
            var v = atom()
            while (i < s.length && s[i] == '%') { i++; v = v.divide(BigDecimal(100), MC); lastPercent = i }
            return v
        }

        private fun atom(): BigDecimal {
            require(i < s.length)
            if (s[i] == '(') {
                i++
                val v = sum()
                if (i < s.length && s[i] == ')') i++ // a bracket left open is closed at the end
                return v
            }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            require(i > start)
            return BigDecimal(s.substring(start, i))
        }
    }
}
