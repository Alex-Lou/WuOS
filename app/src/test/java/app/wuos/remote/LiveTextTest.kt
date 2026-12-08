package app.wuos.remote

import app.wuos.remote.LiveText.Edit
import app.wuos.remote.LiveText.SENTINEL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTextTest {
    @Test fun aLetterTypedIsSent() {
        assertEquals(listOf(Edit.Type("a")), LiveText.edits(SENTINEL, SENTINEL + "a"))
        assertEquals(listOf(Edit.Type("lut")), LiveText.edits(SENTINEL + "sa", SENTINEL + "salut"))
    }

    @Test fun backspaceOnTheSentinelIsSeen() {
        // Nothing typed yet: the keyboard deletes one space of the sentinel.
        assertEquals(listOf(Edit.Back), LiveText.edits(SENTINEL, SENTINEL.dropLast(1)))
        assertTrue(LiveText.reset(SENTINEL.dropLast(1)))
    }

    @Test fun backspaceOnTextIsSeen() {
        assertEquals(listOf(Edit.Back), LiveText.edits(SENTINEL + "ab", SENTINEL + "a"))
        assertEquals(listOf(Edit.Back, Edit.Back, Edit.Back), LiveText.edits(SENTINEL + "abc", SENTINEL))
    }

    @Test fun aCorrectedWordIsDeletedAndWrittenAgain() {
        assertEquals(
            listOf(Edit.Back, Edit.Back, Edit.Back, Edit.Type("our ")),
            LiveText.edits(SENTINEL + "bonjuor", SENTINEL + "bonjour "),
        )
    }

    @Test fun aNewLineIsEnter() {
        assertEquals(listOf(Edit.Type("ok"), Edit.Enter), LiveText.edits(SENTINEL, SENTINEL + "ok\n"))
        assertEquals(listOf(Edit.Enter, Edit.Type("b")), LiveText.edits(SENTINEL + "a", SENTINEL + "a\nb"))
        assertTrue(LiveText.reset(SENTINEL + "ok\n"))
    }

    @Test fun anEmojiIsOneBackspace() {
        assertEquals(listOf(Edit.Back), LiveText.edits(SENTINEL + "😀", SENTINEL))
    }

    @Test fun nothingChangedSendsNothing() {
        assertEquals(emptyList<Edit>(), LiveText.edits(SENTINEL + "a", SENTINEL + "a"))
    }

    @Test fun resetsOnlyWhenNeeded() {
        assertFalse(LiveText.reset(SENTINEL))
        assertFalse(LiveText.reset(SENTINEL + "salut"))
        assertTrue(LiveText.reset(""))
        assertTrue(LiveText.reset(SENTINEL + "x".repeat(LiveText.LIMIT)))
    }
}
