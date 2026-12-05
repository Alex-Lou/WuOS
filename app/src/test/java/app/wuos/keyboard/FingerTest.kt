package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FingerTest {
    @Test
    fun aWordKeptAsTypedTeachesWhereTheFingerLands() {
        val f = Finger()
        repeat(60) { f.touched("e", 0.25f, 0.2f); f.kept() }
        val a = f.aim("e")!!
        assertEquals(0.25f, a[0], 0.02f)
        assertEquals(0.2f, a[1], 0.02f)
        assertNull(f.aim("r"))
    }

    @Test
    fun anErasedOrCorrectedWordTeachesNothing() {
        val f = Finger()
        f.touched("e", 0.3f, 0f); f.dropped(); f.kept()
        assertNull(f.aim("e"))
    }

    @Test
    fun theAimNeverLeavesItsKey() {
        val f = Finger()
        repeat(500) { f.touched("a", 0.5f, -0.5f); f.kept() }
        assertEquals(Finger.MAX, f.aim("a")!![0], 0.0001f)
        assertEquals(-Finger.MAX, f.aim("a")!![1], 0.0001f)
    }

    @Test
    fun aTapFarFromTheCentreIsNotLearnedFrom() {
        val f = Finger()
        f.touched("z", 0.9f, 0f); f.kept()
        assertNull(f.aim("z"))
    }

    @Test
    fun keptAcrossAClose() {
        val f = Finger()
        repeat(40) { f.touched("q", -0.2f, 0.1f); f.kept() }
        val file = kotlin.io.path.createTempFile().toFile()
        file.writeText(f.text())
        val g = Finger.load(file)
        assertEquals(f.aim("q")!![0], g.aim("q")!![0], 0.0001f)
        assertTrue(file.delete())
    }
}
