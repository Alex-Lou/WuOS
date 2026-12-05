package app.wuos.calc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalcTest {
    @Test fun sums() {
        assertEquals("14", Calc.result("2+3×4"))
        assertEquals("20", Calc.result("(2+3)×4"))
        assertEquals("0,3", Calc.result("0,1+0,2"))
        assertEquals("-4", Calc.result("−2×2"))
        assertEquals("2,5", Calc.result("5÷2"))
        assertEquals("0,3333333333333333", Calc.result("1÷3"))
        assertEquals("1 234 567", Calc.result("1234567"))
        assertEquals("14", Calc.result("(2+3×4")) // bracket left open
    }

    @Test fun percent() {
        assertEquals("220", Calc.result("200+10%"))
        assertEquals("180", Calc.result("200−10%"))
        assertEquals("20", Calc.result("200×10%"))
        assertEquals("0,5", Calc.result("50%"))
    }

    @Test fun notFinished() {
        assertNull(Calc.result(""))
        assertNull(Calc.result("2+"))
        assertNull(Calc.result("5÷0"))
        assertNull(Calc.result("2×(3"+")+)"))
    }
}
