package app.wuos

import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.wuos.viewer.Handed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ImageViewerActivityTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun anotherAppsImageOpensInTheViewer() {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://some.app/photo.jpg"), "image/jpeg")
        assertEquals(ImageViewerActivity::class.java.name, app.packageManager.resolveActivity(view, 0)?.activityInfo?.name)
    }

    @Test
    fun foldUpsFolderOpensTheViewerThatAnswers() {
        val folder = Intent(Handed.ACTION_VIEW_IMAGES).setPackage(app.packageName)
        assertEquals(ImageViewerResultActivity::class.java.name, app.packageManager.resolveActivity(folder, 0)?.activityInfo?.name)
    }

    @Test
    fun nothingToShowClosesAtOnce() {
        val window = Robolectric.buildActivity(ImageViewerActivity::class.java, Intent(Intent.ACTION_VIEW)).create()
        assertTrue(window.get().isFinishing)
        window.destroy()
    }

    @Test
    fun anUnreadableImageNeverTakesTheWindowDown() {
        val uri = Uri.parse("content://nobody.here/missing.png")
        val intent = Intent(Handed.ACTION_VIEW_IMAGES).setClassName(app, ImageViewerResultActivity::class.java.name)
            .putExtra(Handed.EXTRA_PATHS, arrayOf("/storage/emulated/0/missing.png")).putExtra(Handed.EXTRA_INDEX, 0)
        intent.clipData = ClipData.newRawUri("", uri)
        val window = Robolectric.buildActivity(ImageViewerResultActivity::class.java, intent).setup()
        assertFalse(window.get().isFinishing)
        window.pause().stop().destroy()
    }
}
