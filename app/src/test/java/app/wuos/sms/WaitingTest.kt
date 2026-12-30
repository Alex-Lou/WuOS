package app.wuos.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** An SMS Android refused to keep is never lost. */
@RunWith(RobolectricTestRunner::class)
class WaitingTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { java.io.File(folder.root, "w.jsonl") }
    private fun one(body: String) = Waiting.One("+33612345678", body, 1000, 900, 2)

    @Test fun keptAsSoonAsAndroidAcceptsThenForgotten() {
        val w = Waiting(file)
        w.add(one("à l'heure\n« deux lignes » 😀"))
        w.add(one("b"))
        assertEquals(0, w.retry { false })
        val seen = mutableListOf<Waiting.One>()
        assertEquals(2, Waiting(file).retry { seen += it; true })
        assertEquals(listOf(one("à l'heure\n« deux lignes » 😀"), one("b")), seen)
        assertFalse(file.exists())
        assertEquals(0, w.retry { true })
    }

    @Test fun onlyTheRefusedStay() {
        val w = Waiting(file)
        listOf("a", "b", "c").forEach { w.add(one(it)) }
        assertEquals(2, w.retry { it.body != "b" })
        val left = mutableListOf<String>()
        w.retry { left += it.body; false }
        assertEquals(listOf("b"), left)
        assertTrue(file.exists())
    }

    @Test fun aLineCutShortDoesNotBlockTheOthers() {
        val w = Waiting(file)
        w.add(one("a"))
        file.appendText("{\"a\":\"+336")
        val seen = mutableListOf<String>()
        w.retry { seen += it.body; true }
        assertEquals(listOf("a"), seen)
    }
}
