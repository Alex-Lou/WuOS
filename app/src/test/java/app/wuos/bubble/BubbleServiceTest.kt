package app.wuos.bubble

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import app.wuos.system.Safety
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSettings
import org.robolectric.util.ReflectionHelpers

/**
 * The bubble built for real (its windows, Compose in them) and touched:
 * a tap opens the small window, a hold the menu, a drag moves it. Any of
 * these crashing fails here, not on the phone (as in v0.1.153).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BubbleServiceTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun allowed() {
        ShadowSettings.setCanDrawOverlays(true)
        Safety.resumeBubble(context)
    }

    /** The windows on screen (Android's own list, read as the tests may). */
    private fun windows(): List<View> {
        val global = ReflectionHelpers.callStaticMethod<Any>(Class.forName("android.view.WindowManagerGlobal"), "getInstance")
        return ReflectionHelpers.getField<ArrayList<View>>(global, "mViews").toList()
    }

    private fun idle() = ShadowLooper.idleMainLooper()

    private fun touch(v: View, action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, action, x, y, 0)
        e.setLocation(x, y)
        v.dispatchTouchEvent(e)
        e.recycle()
    }

    @Test
    fun tapHoldAndDragDoNotCrash() {
        val service = Robolectric.buildService(BubbleService::class.java).create().get()
        idle()
        assertEquals("the bubble alone", 1, windows().size)
        val bubble = windows().first()

        // A tap: the small window opens (Compose and the page inside it).
        touch(bubble, MotionEvent.ACTION_DOWN, 10f, 10f)
        touch(bubble, MotionEvent.ACTION_UP, 10f, 10f)
        idle()
        assertEquals("bubble + small window", 2, windows().size)

        // Again: it closes.
        touch(bubble, MotionEvent.ACTION_DOWN, 10f, 10f)
        touch(bubble, MotionEvent.ACTION_UP, 10f, 10f)
        idle()
        assertEquals(1, windows().size)

        // Held: the menu.
        touch(bubble, MotionEvent.ACTION_DOWN, 10f, 10f)
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        touch(bubble, MotionEvent.ACTION_UP, 10f, 10f)
        idle()
        assertEquals("bubble + menu", 2, windows().size)

        // A drag: the menu goes, the ✕ shows while it moves, then goes.
        touch(bubble, MotionEvent.ACTION_DOWN, 10f, 10f)
        touch(bubble, MotionEvent.ACTION_MOVE, 120f, 200f)
        idle()
        assertTrue(windows().size >= 2)
        touch(bubble, MotionEvent.ACTION_UP, 120f, 200f)
        idle()
        assertEquals(1, windows().size)

        // Dropped on the ✕: no window over the other apps any more (Android's notice goes with it).
        val m = context.resources.displayMetrics
        val at = bubble.layoutParams as android.view.WindowManager.LayoutParams
        val half = 30 * m.density
        val dx = m.widthPixels / 2f - (at.x + half)
        val dy = m.heightPixels - 92 * m.density - (at.y + half)
        touch(bubble, MotionEvent.ACTION_DOWN, 10f, 10f)
        touch(bubble, MotionEvent.ACTION_MOVE, 10f + dx, 10f + dy)
        idle()
        touch(bubble, MotionEvent.ACTION_UP, 10f + dx, 10f + dy)
        idle()
        assertTrue("closed: nothing over the apps", windows().isEmpty())

        // Claude writes: it comes back.
        context.sendBroadcast(android.content.Intent(ClaudeBubble.UNREAD).setPackage(context.packageName).putExtra(ClaudeBubble.COUNT, 1))
        idle()
        assertEquals(1, windows().size)

        service.onDestroy()
        idle()
        assertTrue(windows().isEmpty())
    }

    @Test
    fun pausedAfterACrashItShowsNothing() {
        Safety.pauseBubble(context)
        Robolectric.buildService(BubbleService::class.java).create()
        idle()
        assertFalse(windows().any { it.isAttachedToWindow })
    }
}
