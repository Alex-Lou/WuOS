package app.wuos.camera

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Studio's drawing with Android's own graphics (Robolectric's real ones). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class RenderTest {
    /** 40×20: left half red, right half blue. */
    private fun picture() = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888).apply {
        for (y in 0 until height) for (x in 0 until width) setPixel(x, y, if (x < 20) Color.RED else Color.BLUE)
    }

    @Test fun noEditGivesThePictureBack() {
        val out = Render.apply(picture(), EditState())
        assertEquals(40, out.width); assertEquals(20, out.height)
        assertEquals(Color.RED, out.getPixel(5, 10))
        assertEquals(Color.BLUE, out.getPixel(35, 10))
    }

    @Test fun aQuarterTurnPutsTheLeftOnTop() {
        val out = Render.apply(picture(), EditState(quarter = 1))
        assertEquals(20, out.width); assertEquals(40, out.height)
        assertEquals(Color.RED, out.getPixel(10, 5))
        assertEquals(Color.BLUE, out.getPixel(10, 35))
    }

    @Test fun theCropCuts() {
        val out = Render.apply(picture(), EditState(crop = Crop(0.5f, 0f, 1f, 1f)))
        assertEquals(20, out.width)
        assertEquals(Color.BLUE, out.getPixel(10, 10))
        // The crop tab's picture is not cut.
        assertEquals(40, Render.apply(picture(), EditState(crop = Crop(0.5f, 0f, 1f, 1f)), geometry = false).width)
    }

    @Test fun blackAndWhiteFilterIsGrey() {
        val out = Render.look(picture(), Filters.byId("nb").matrix, 0f)
        val p = out.getPixel(5, 10)
        assertEquals(Color.red(p), Color.green(p))
        assertEquals(Color.green(p), Color.blue(p))
    }

    @Test fun vignetteDarkensTheCornersOnly() {
        val white = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val out = Render.apply(white, EditState(vignette = 100f))
        assertTrue(Color.red(out.getPixel(1, 1)) < 150)
        assertEquals(255, Color.red(out.getPixel(50, 50)))
    }

    @Test fun samplingKeepsTheLongSideUnderTheCap() {
        assertEquals(1, Render.sampleFor(4000, 3000, 4096))
        assertEquals(2, Render.sampleFor(8160, 6120, 4096))
        assertEquals(4, Render.sampleFor(4000, 3000, 1600))
    }

    @Test fun histogramCountsEveryPixelOfTheSmallCopy() {
        val h = Render.histogram(picture())
        assertEquals(800, h.sum())
    }
}
