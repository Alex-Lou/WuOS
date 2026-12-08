package app.wuos.apps

/**
 * The choices of a download and an install, in plain Kotlin (tested), for
 * [Installer] (WuOS's home, its store, the update card, the night's updates,
 * and Wu Store on its own):
 *  - how long to wait before trying again after a network error ([backoffMs]);
 *  - whether a download goes on from what is already on the phone (HTTP Range,
 *    [resumeFrom], [answer]);
 *  - whether the phone has room for it ([enoughSpace]);
 *  - one install at a time per app ([SingleFlight]);
 *  - what to do, at the next start, with an install cut by the app's end ([recovery]).
 */
object InstallNet {
    /** Tries of one download (the first, then 3 more after a network error). */
    const val TRIES = 4

    /** The wait before try [attempt] (1 = the first retry): 1 s, 2 s, 4 s… never more than [MAX_BACKOFF_MS]. */
    fun backoffMs(attempt: Int): Long =
        if (attempt <= 0) 0L else minOf(MAX_BACKOFF_MS, 1_000L shl minOf(attempt - 1, 10))

    const val MAX_BACKOFF_MS = 15_000L

    /** An answer of the server worth trying again (a moment's trouble), not a « no » (404, 403…). */
    fun retryable(code: Int): Boolean = code == 408 || code == 429 || code in 500..599

    /**
     * Where to start: the bytes already on the phone ([have]) of the same
     * address ([sameUrl]), unless they are already all of it ([size], when
     * known) or more: then from the start.
     */
    fun resumeFrom(have: Long, sameUrl: Boolean, size: Long?): Long = when {
        !sameUrl || have <= 0 -> 0
        size != null && size > 0 && have >= size -> 0
        else -> have
    }

    /** What to do with the server's answer to a download from [asked] bytes on. */
    enum class Answer { APPEND, FROM_START, START_OVER, RETRY, FAIL }

    /**
     * [code] the HTTP answer, [rangeStart] where its Content-Range starts (206).
     * 206 at the asked place: added to what is there. 200: the whole file
     * (the server ignores Range), written from the start. 416: what is there
     * does not fit (the file changed): thrown away, asked again from the start.
     */
    fun answer(code: Int, asked: Long, rangeStart: Long?): Answer = when {
        code == 206 && asked > 0 && rangeStart == asked -> Answer.APPEND
        code == 206 -> Answer.START_OVER // a part we did not ask for: never glued on
        code == 200 -> Answer.FROM_START
        code == 416 -> Answer.START_OVER
        retryable(code) -> Answer.RETRY
        else -> Answer.FAIL
    }

    /** « bytes 1000-1999/2000 » → 1000; null if it is not that. */
    fun rangeStart(contentRange: String?): Long? =
        contentRange?.let { Regex("""^bytes\s+(\d+)-\d+/(\d+|\*)$""").find(it.trim()) }?.groupValues?.get(1)?.toLongOrNull()

    /**
     * Room for the download and Android's own copy of it (the install session),
     * plus a margin: [free] bytes free, [size] the whole file (unknown: only the
     * margin), [have] bytes already downloaded.
     */
    fun enoughSpace(free: Long, size: Long?, have: Long): Boolean {
        if (free < 0) return true // unknown: Android says it at the install if it is short
        val whole = size?.takeIf { it > 0 } ?: 0L
        return free >= (whole - have).coerceAtLeast(0) + whole + SPACE_MARGIN
    }

    /** What is kept free on the phone beyond the app itself. */
    const val SPACE_MARGIN = 50L * 1024 * 1024

    /** « 120 Mo »: what to free when there is not enough room. */
    fun spaceNeeded(free: Long, size: Long?, have: Long): Long {
        val whole = size?.takeIf { it > 0 } ?: 0L
        return ((whole - have).coerceAtLeast(0) + whole + SPACE_MARGIN - free).coerceAtLeast(0)
    }

    /**
     * One install at a time per app, whoever asks (the store, the update card,
     * the night). A claim left behind (an answer of Android that never came)
     * lapses after [ttlMs]. Safe from any thread.
     */
    class SingleFlight(private val ttlMs: Long = 15 * 60_000L, private val clock: () -> Long = System::currentTimeMillis) {
        private val since = HashMap<String, Long>()

        /** True: [key] is now ours to install; false: it is already going on. */
        @Synchronized
        fun claim(key: String): Boolean {
            val now = clock()
            val at = since[key]
            if (at != null && now - at < ttlMs) return false
            since[key] = now
            return true
        }

        @Synchronized
        fun release(key: String) { since.remove(key) }

        @Synchronized
        fun busy(key: String): Boolean = since[key]?.let { clock() - it < ttlMs } == true
    }

    // ------------------------------------------------------------ an install cut by the app's end

    /** An install handed to Android, written down: its session, the process that made it, whether it was committed. */
    data class Record(val session: Int, val pid: Int, val committed: Boolean) {
        fun encode() = "$session|$pid|${if (committed) 1 else 0}"

        companion object {
            fun decode(text: String?): Record? {
                val p = text?.split('|')?.takeIf { it.size == 3 } ?: return null
                val session = p[0].toIntOrNull() ?: return null
                val pid = p[1].toIntOrNull() ?: return null
                return Record(session, pid, p[2] == "1")
            }
        }
    }

    enum class Recovery { KEEP, ABANDON, FORGET }

    /**
     * At a start, for an install written down: one of this very process goes
     * on (KEEP); a session no longer there was finished by Android (FORGET); one
     * never committed was cut while the file was given to Android: dropped
     * (ABANDON, its space given back); one committed waits for Android's
     * answer, which comes to the app even after its end (KEEP).
     */
    fun recovery(r: Record, myPid: Int, sessionThere: Boolean): Recovery = when {
        r.pid == myPid -> Recovery.KEEP
        !sessionThere -> Recovery.FORGET
        !r.committed -> Recovery.ABANDON
        else -> Recovery.KEEP
    }
}
