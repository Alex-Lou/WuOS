package app.wuos.mail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One load at a time for one kind of thing (opening a mail, a folder,
 * switching account, sending). A tap on what is loading already is ignored
 * (no double open, no two loads of the same thing); asking for something
 * else stops the load under way first. [key] says what is loading (null:
 * nothing), for the screen to show a little loader on just that thing;
 * [failed] what did not work, to offer « Réessayer ». Both are Compose
 * state: what shows them redraws by itself. Used from one thread (the screen's).
 */
class Flight(private val scope: CoroutineScope) {
    /** What is loading now, or null. */
    var key by mutableStateOf<String?>(null)
        private set
    /** What failed last (its block said false), until it is tried again or something else is asked. */
    var failed by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null
    private var again: (() -> Unit)? = null

    /** Whether [key] is loading now. */
    fun loading(key: String) = this.key == key

    /**
     * Runs [block] for [key] (true: it worked). False when [key] is loading
     * already: the tap is ignored. Anything else loading is stopped first.
     */
    fun run(key: String, block: suspend () -> Boolean): Boolean {
        if (job?.isActive == true && this.key == key) return false
        job?.cancel()
        failed = null; again = null
        // Started only once known as the one under way, so its end can tell it is still the current one.
        val j = scope.launch(start = CoroutineStart.LAZY) {
            var ok = false
            try {
                ok = block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never a crash for a load: it just failed (« Réessayer »).
                ok = false
            } finally {
                if (job === coroutineContext[Job]) {
                    job = null
                    this@Flight.key = null
                    if (!ok && coroutineContext[Job]?.isCancelled != true) { failed = key; again = { run(key, block) } }
                }
            }
        }
        job = j
        this.key = key
        j.start()
        return true
    }

    /** The last failed load, once more (nothing if none). */
    fun retry() { again?.invoke() }

    /** Stops what is loading (another account shown, the screen left…); nothing is said failed. */
    fun cancel() {
        job?.cancel()
        job = null
        key = null; failed = null; again = null
    }
}
