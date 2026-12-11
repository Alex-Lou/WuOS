package app.wuos.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropMathTest {
    private val eps = 1e-3f

    @Test fun straightNeedsNoZoom() {
        assertEquals(1f, CropMath.coverScale(4000f, 3000f, 0f), eps)
        val s = CropMath.coverScale(4000f, 3000f, 10f)
        assertTrue(s > 1f)
        assertEquals(s, CropMath.coverScale(4000f, 3000f, -10f), eps)
    }

    @Test fun ratiosAreCentredAndTurnWithThePicture() {
        // A landscape 4000×3000 picture in 16:9: full width, shorter.
        val wide = CropMath.centred(4000f, 3000f, Ratio.R16_9.aspect(4000f, 3000f))
        assertEquals(0f, wide.l, eps); assertEquals(1f, wide.r, eps)
        assertEquals(16f / 9f, wide.w * 4000f / (wide.h * 3000f), eps)
        assertEquals(0.5f, (wide.t + wide.b) / 2f, eps)
        // A portrait picture gets a portrait crop.
        val tall = CropMath.centred(3000f, 4000f, Ratio.R16_9.aspect(3000f, 4000f))
        assertEquals(9f / 16f, tall.w * 3000f / (tall.h * 4000f), eps)
        // Square: the short side.
        val sq = CropMath.centred(4000f, 3000f, Ratio.SQUARE.aspect(4000f, 3000f))
        assertEquals(sq.w * 4000f, sq.h * 3000f, 0.5f)
        assertEquals(1f, sq.h, eps)
        assertEquals(Crop.FULL, CropMath.centred(4000f, 3000f, Ratio.FREE.aspect(4000f, 3000f)))
    }

    @Test fun oneToOneIsTheCentreSquare() {
        assertEquals(Triple(500, 0, 3000), CropMath.centreSquare(4000, 3000))
        assertEquals(Triple(0, 500, 3000), CropMath.centreSquare(3000, 4000))
        assertEquals(Triple(0, 0, 100), CropMath.centreSquare(100, 100))
    }

    @Test fun aFreeCornerFollowsTheFingerAndStaysInside() {
        val c = Crop(0.2f, 0.2f, 0.8f, 0.8f)
        val moved = CropMath.dragCorner(c, 2, 0.1f, 0.05f, 1000f, 1000f, null)
        assertEquals(Crop(0.2f, 0.2f, 0.9f, 0.85f), moved.rounded())
        // Pulled past the edge: held at it; the opposite corner never moves.
        val out = CropMath.dragCorner(c, 0, -0.9f, -0.9f, 1000f, 1000f, null)
        assertEquals(Crop(0f, 0f, 0.8f, 0.8f), out.rounded())
        // Pushed past the opposite corner: the smallest crop, not a flipped one.
        val tiny = CropMath.dragCorner(c, 2, -0.9f, -0.9f, 1000f, 1000f, null)
        assertEquals(CropMath.MIN, tiny.w, eps); assertEquals(CropMath.MIN, tiny.h, eps)
        assertEquals(0.2f, tiny.l, eps); assertEquals(0.2f, tiny.t, eps)
    }

    @Test fun aRatioCornerKeepsItsRatio() {
        val w = 4000f; val h = 3000f
        val aspect = Ratio.R4_3.aspect(w, h)!!
        val c = CropMath.centred(w, h, Ratio.SQUARE.aspect(w, h))
        for ((dx, dy) in listOf(0.05f to 0.3f, -0.4f to 0.01f, 0.5f to 0.5f, -0.02f to -0.02f)) {
            for (corner in 0..3) {
                val m = CropMath.dragCorner(c, corner, dx, dy, w, h, aspect)
                assertEquals("corner $corner by $dx,$dy", aspect, m.w * w / (m.h * h), 0.01f)
                assertTrue(m.l >= -eps && m.t >= -eps && m.r <= 1f + eps && m.b <= 1f + eps)
            }
        }
    }

    @Test fun movingKeepsTheSizeAndStaysInside() {
        val c = Crop(0.1f, 0.1f, 0.5f, 0.6f)
        val m = CropMath.move(c, 0.8f, -0.5f)
        assertEquals(c.w, m.w, eps); assertEquals(c.h, m.h, eps)
        assertEquals(1f, m.r, eps); assertEquals(0f, m.t, eps)
    }

    @Test fun noEditIsTheIdentity() {
        val g = CropMath.geometry(4000, 3000, 0, 0f, Crop.FULL)
        assertEquals(4000, g.width); assertEquals(3000, g.height)
        assertPoint(123f to 456f, g.map(123f, 456f))
    }

    @Test fun quarterTurnsGoClockwise() {
        val g = CropMath.geometry(400, 300, 1, 0f, Crop.FULL)
        assertEquals(300, g.width); assertEquals(400, g.height)
        // Top-left goes top-right, top-right goes bottom-right.
        assertPoint(300f to 0f, g.map(0f, 0f))
        assertPoint(300f to 400f, g.map(400f, 0f))
        assertPoint(0f to 0f, g.map(0f, 300f))
        val half = CropMath.geometry(400, 300, 2, 0f, Crop.FULL)
        assertPoint(400f to 300f, half.map(0f, 0f))
        val three = CropMath.geometry(400, 300, 3, 0f, Crop.FULL)
        assertPoint(0f to 400f, three.map(0f, 0f))
        // Turns wrap around.
        assertEquals(CropMath.geometry(400, 300, 5, 0f, Crop.FULL), g)
    }

    @Test fun theCropCutsTheTurnedPicture() {
        val g = CropMath.geometry(400, 300, 1, 0f, Crop(0.5f, 0.25f, 1f, 0.75f))
        assertEquals(150, g.width); assertEquals(200, g.height)
        // The turned picture's point (150, 100) is the crop's top-left: the source's (100, 150).
        assertPoint(0f to 0f, g.map(100f, 150f))
    }

    @Test fun straightenedPictureStillCoversItsFrame() {
        for (deg in listOf(-45f, -12.5f, 3f, 30f, 45f)) {
            for (q in 0..3) {
                val g = CropMath.geometry(4000, 3000, q, deg, Crop(0.1f, 0.05f, 0.9f, 0.95f))
                // Every corner of what comes out maps back inside the source: no empty corner.
                val det = g.a * g.e - g.b * g.d
                for ((x, y) in listOf(0f to 0f, g.width.toFloat() to 0f, g.width.toFloat() to g.height.toFloat(), 0f to g.height.toFloat())) {
                    val px = x - g.c; val py = y - g.f
                    val sx = (g.e * px - g.b * py) / det
                    val sy = (-g.d * px + g.a * py) / det
                    assertTrue("$deg° q$q: $sx,$sy", sx >= -1f && sx <= 4001f && sy >= -1f && sy <= 3001f)
                }
            }
        }
    }

    @Test fun straightenTurnsAroundTheCentre() {
        val g = CropMath.geometry(400, 300, 0, 20f, Crop.FULL)
        assertPoint(200f to 150f, g.map(200f, 150f))
    }

    private fun assertPoint(want: Pair<Float, Float>, got: Pair<Float, Float>) {
        assertEquals(want.first, got.first, 0.01f)
        assertEquals(want.second, got.second, 0.01f)
    }

    private fun Crop.rounded() = Crop(r(l), r(t), r(r), r(b))
    private fun r(v: Float) = Math.round(v * 1000f) / 1000f
}
