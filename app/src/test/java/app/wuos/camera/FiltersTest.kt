package app.wuos.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FiltersTest {
    private fun close(a: FloatArray, b: FloatArray) = assertArrayEquals(a, b, 1e-3f)

    @Test fun concatWithIdentityChangesNothing() {
        val m = Colors.chain(Colors.saturation(1.4f), Colors.contrast(1.2f))
        close(m, Colors.concat(Colors.IDENTITY, m))
        close(m, Colors.concat(m, Colors.IDENTITY))
    }

    @Test fun chainAppliesTheFirstStepFirst() {
        // ×2 then +10: 100 → 210. +10 then ×2: 100 → 220.
        val scaleThenAdd = Colors.chain(Colors.scaleOffset(2f), Colors.scaleOffset(1f, 10f))
        val addThenScale = Colors.chain(Colors.scaleOffset(1f, 10f), Colors.scaleOffset(2f))
        assertEquals(210f, Colors.apply(scaleThenAdd, 100f, 100f, 100f)[0], 1e-3f)
        assertEquals(220f, Colors.apply(addThenScale, 100f, 100f, 100f)[0], 1e-3f)
    }

    @Test fun composedMatrixEqualsStepByStep() {
        val a = Colors.warmth(0.6f); val b = Colors.contrast(1.3f); val c = Colors.saturation(0.5f)
        val all = Colors.chain(a, b, c)
        var px = floatArrayOf(120f, 80f, 200f)
        for (m in listOf(a, b, c)) px = Colors.apply(m, px[0], px[1], px[2])
        // Inside 0…255 all along, so no clipping between the steps.
        assertArrayEquals(px, Colors.apply(all, 120f, 80f, 200f), 0.01f)
    }

    @Test fun intensityGoesFromNothingToTheFilter() {
        val f = Filters.byId("film")
        assertTrue(Colors.isIdentity(f.at(0f)))
        close(f.matrix, f.at(1f))
        val half = f.at(0.5f)
        for (i in half.indices) assertEquals((Colors.IDENTITY[i] + f.matrix[i]) / 2f, half[i], 1e-4f)
        // Outside 0…1: held at the ends.
        close(f.matrix, f.at(3f))
    }

    @Test fun theStripHasItsFilters() {
        val ids = Filters.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(Filters.all.size in 10..12)
        listOf("Naturel", "Doux", "Vif", "Chaud", "Froid", "Film", "N&B").forEach { name -> assertTrue(name, Filters.all.any { it.label == name }) }
        assertTrue(Colors.isIdentity(Filters.all[0].matrix))
        assertTrue(Filters.all[0].natural)
        Filters.all.drop(1).forEach { assertFalse(it.label, Colors.isIdentity(it.matrix)) }
    }

    @Test fun unknownFilterIsNatural() {
        assertEquals(Filters.NATURAL, Filters.byId("gone").id)
        assertEquals(Filters.NATURAL, Filters.byId(null).id)
    }

    @Test fun blackAndWhiteIsGrey() {
        val out = Colors.apply(Filters.byId("nb").matrix, 200f, 60f, 30f)
        assertEquals(out[0], out[1], 0.01f)
        assertEquals(out[1], out[2], 0.01f)
    }

    @Test fun warmIsWarmerAndColdIsColder() {
        val grey = 128f
        val warm = Colors.apply(Filters.byId("chaud").matrix, grey, grey, grey)
        val cold = Colors.apply(Filters.byId("froid").matrix, grey, grey, grey)
        assertTrue(warm[0] > warm[2])
        assertTrue(cold[2] > cold[0])
    }

    @Test fun levelsStretch() {
        val m = Colors.levels(50f, 200f)
        assertEquals(0f, Colors.apply(m, 50f, 50f, 50f)[0], 0.01f)
        assertEquals(255f, Colors.apply(m, 200f, 200f, 200f)[0], 0.01f)
        assertEquals(127.5f, Colors.apply(m, 125f, 125f, 125f)[0], 0.01f)
    }
}
