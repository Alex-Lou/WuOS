package app.wuos.camera

import android.app.Application
import android.graphics.Matrix
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Android's own Matrix (Robolectric's real graphics): the picked corners land on the flat page's corners. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class StraightenTest {
    @Test fun cornersMapOntoThePage() {
        val c = floatArrayOf(40f, 30f, 620f, 60f, 600f, 900f, 20f, 860f)
        val (w, h) = Corners.size(c)
        val m = Matrix()
        m.setPolyToPoly(c, 0, Corners.target(w, h), 0, 4)
        val mapped = c.copyOf().also { m.mapPoints(it) }
        assertArrayEquals(Corners.target(w, h), mapped, 0.5f)
    }
}
