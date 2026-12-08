package app.wuos.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateQueueTest {
    @Test fun orderKeepsGivenOrderDropsRepeatsAndPutsOwnLast() {
        assertEquals(listOf("b", "c", "a"), UpdateQueue.order(listOf("a", "b", "a", "c"), own = "a"))
        assertEquals(listOf("x", "y"), UpdateQueue.order(listOf("x", "y", "x"), own = "wuos"))
        assertEquals(emptyList<String>(), UpdateQueue.order(emptyList(), own = "a"))
    }

    @Test fun aFailureDoesNotStopTheOthers() {
        var r = UpdateQueue.Run(3)
        r = r.record("a", true)
        assertFalse(r.over)
        r = r.record("b", false)
        r = r.record("c", true)
        assertTrue(r.over)
        assertEquals(listOf("a", "c"), r.done)
        assertEquals(listOf("b"), r.failed)
    }

    @Test fun anAnswerCountsOnce() {
        val r = UpdateQueue.Run(2).record("a", false).record("a", true)
        assertEquals(emptyList<String>(), r.done)
        assertEquals(listOf("a"), r.failed)
    }

    @Test fun summaries() {
        val name = { p: String -> p.uppercase() }
        assertNull(UpdateQueue.summary(UpdateQueue.Run(1, done = listOf("a")), name))
        assertEquals("2 apps mises à jour", UpdateQueue.summary(UpdateQueue.Run(2, done = listOf("a", "b")), name))
        assertEquals("2 sur 3 mises à jour · pas installée : C", UpdateQueue.summary(UpdateQueue.Run(3, listOf("a", "b"), listOf("c")), name))
        assertEquals("Aucune app mise à jour · pas installée : A, B", UpdateQueue.summary(UpdateQueue.Run(2, failed = listOf("a", "b")), name))
    }
}
