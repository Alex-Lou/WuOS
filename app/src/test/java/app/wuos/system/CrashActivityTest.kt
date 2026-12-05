package app.wuos.system

import android.app.Application
import android.content.Intent
import android.widget.Button
import android.widget.ScrollView
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CrashActivityTest {
    @Test
    fun theReportSaysWhatAndWhere() {
        val t = CrashActivity.text(Date(0), 157, "15 (API 35)", "Xiaomi X", "app.wuos", "main", "java.lang.IllegalStateException: boom")
        assertTrue("build 157" in t && "Xiaomi X" in t && "boom" in t && "app.wuos" in t)
    }

    @Test
    fun aCrashShowsItsScreenAndItsWayOut() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertTrue(CrashActivity.show(app, "app.wuos", Thread.currentThread(), IllegalStateException("boom")))
        val started = shadowOf(app).nextStartedActivity
        assertTrue(started.component?.className == CrashActivity::class.java.name)

        val screen = Robolectric.buildActivity(CrashActivity::class.java, Intent(started)).setup().get()
        val column = (screen.window.decorView.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0) as ScrollView).getChildAt(0) as LinearLayout
        val buttons = (0 until column.childCount).map { column.getChildAt(it) }.filterIsInstance<Button>()
        assertTrue(buttons.size == 5)
        // « Passer à l'accueil d'Android »: something opens (Android's home, or its home settings).
        buttons[0].performClick()
        assertTrue(shadowOf(screen).nextStartedActivity != null)
        assertTrue(screen.isFinishing)
    }
}
