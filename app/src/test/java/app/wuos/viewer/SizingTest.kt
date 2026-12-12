package app.wuos.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SizingTest {
    @Test fun aBigPhotoIsReadAtTheScreensSize() {
        // 4000 × 3000 on a 1080 × 2400 screen: as wide as the screen.
        assertEquals(Sizing.Px(1080, 810), Sizing.target(4000, 3000, 1080, 2400))
        // A tall one: as high as the screen.
        assertEquals(Sizing.Px(1800, 2400), Sizing.target(3000, 4000, 2400, 2400))
    }

    @Test fun neverMoreThanTheImageItself() {
        assertEquals(Sizing.Px(640, 480), Sizing.target(640, 480, 1080, 2400))
        assertEquals(Sizing.Px(640, 480), Sizing.target(640, 480, 1080, 2400, zoom = Sizing.ZOOMED))
    }

    @Test fun zoomedInReadsMore() {
        val base = Sizing.target(4000, 3000, 1080, 2400)
        val zoomed = Sizing.target(4000, 3000, 1080, 2400, zoom = Sizing.ZOOMED)
        assertEquals(Sizing.Px(2700, 2025), zoomed)
        assertTrue(zoomed.width > base.width)
    }

    @Test fun memoryIsCapped() {
        // 200 megapixels, zoomed in on a big tablet: at most 4096 on the long side and 12 MP.
        val t = Sizing.target(16320, 12240, 2800, 2800, zoom = 3f)
        assertTrue(maxOf(t.width, t.height) <= Sizing.MAX_SIDE)
        assertTrue(t.width.toLong() * t.height <= Sizing.MAX_PIXELS)
        assertEquals(16320.0 / 12240, t.width.toDouble() / t.height, 0.01)
        // A long panorama: its long side capped.
        val p = Sizing.target(30000, 2000, 2400, 2400, zoom = 3f)
        assertTrue(p.width in Sizing.MAX_SIDE - 1..Sizing.MAX_SIDE)
        assertTrue(p.height >= 1)
    }

    @Test fun pixelCapOnItsOwn() {
        val t = Sizing.target(4000, 4000, 4000, 4000, maxSide = 10000, maxPixels = 4_000_000)
        assertTrue(t.width.toLong() * t.height <= 4_000_000)
        assertEquals(2000, t.width)
    }

    @Test fun unknownSizeGivesTheBox() {
        assertEquals(Sizing.Px(1080, 2400), Sizing.target(0, 0, 1080, 2400))
        assertEquals(Sizing.Px(1, 1), Sizing.target(-1, 5, 0, 0))
    }

    @Test fun neverZero() {
        assertEquals(Sizing.Px(1, 1), Sizing.half(Sizing.half(Sizing.Px(1, 1))))
        val thin = Sizing.target(1, 50000, 100, 100)
        assertTrue(thin.width >= 1 && thin.height >= 1)
        assertEquals(Sizing.Px(540, 405), Sizing.half(Sizing.Px(1080, 810)))
    }
}
