package app.wuos.mail

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightTest {
    /** Lets the started loads run until they wait. */
    private suspend fun settle() = repeat(5) { yield() }

    @Test fun aSecondTapOnWhatLoadsIsIgnored() = runBlocking(Dispatchers.Unconfined) {
        val f = Flight(this)
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        assertTrue(f.run("open:a@x:1") { runs++; gate.await(); true })
        assertFalse(f.run("open:a@x:1") { runs++; true })
        settle()
        assertEquals(1, runs)
        assertTrue(f.loading("open:a@x:1"))
        gate.complete(Unit)
        settle()
        assertNull(f.key)
        assertNull(f.failed)
    }

    @Test fun anotherMailStopsTheOneLoading() = runBlocking(Dispatchers.Unconfined) {
        val f = Flight(this)
        val never = CompletableDeferred<Unit>()
        var firstEnded = false
        var firstStopped = false
        f.run("open:a@x:1") {
            try { never.await(); firstEnded = true } catch (e: kotlinx.coroutines.CancellationException) { firstStopped = true; throw e }
            true
        }
        settle()
        var second = false
        f.run("open:a@x:2") { second = true; true }
        settle()
        assertTrue(firstStopped)
        assertFalse(firstEnded)
        assertTrue(second)
        // The first one's end did not clear what the second one says, nor said it failed.
        assertNull(f.key)
        assertNull(f.failed)
    }

    @Test fun aFailureCanBeTriedAgain() = runBlocking(Dispatchers.Unconfined) {
        val f = Flight(this)
        var tries = 0
        f.run("refresh:a@x") { tries++; tries > 1 }
        settle()
        assertEquals("refresh:a@x", f.failed)
        f.retry()
        settle()
        assertEquals(2, tries)
        assertNull(f.failed)
    }

    @Test fun aCrashInALoadIsAFailureNotACrash() = runBlocking(Dispatchers.Unconfined) {
        val f = Flight(this)
        f.run("send") { error("boom") }
        settle()
        assertEquals("send", f.failed)
        assertNull(f.key)
    }

    @Test fun cancelStopsWithoutFailure() = runBlocking(Dispatchers.Unconfined) {
        val f = Flight(this)
        val never = CompletableDeferred<Unit>()
        var stopped = false
        f.run("switch:b@x") {
            try { never.await() } catch (e: kotlinx.coroutines.CancellationException) { stopped = true; throw e }
            true
        }
        settle()
        f.cancel()
        settle()
        assertTrue(stopped)
        assertNull(f.key)
        assertNull(f.failed)
        // Free again for the same thing.
        assertTrue(f.run("switch:b@x") { true })
    }
}
