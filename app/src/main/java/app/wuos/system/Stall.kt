package app.wuos.system

import android.content.Context
import android.os.Looper

/**
 * WuOS's screen slow (not frozen): the [Watchdog]'s beat, each second while
 * WuOS is in front, gives it away. A beat late by more than two seconds:
 * the screen thread's stack is written once to the health journal
 * (« Lenteur »), at most once every [EVERY_MS], never in the background
 * (the watchdog only runs while WuOS is in front). Costs nothing more than
 * the watchdog already does.
 */
object Stall {
    /** One beat a second, plus two seconds to answer. */
    const val LATE_MS = 3_000L
    /** At most one « Lenteur » every ten minutes. */
    const val EVERY_MS = 10 * 60_000L

    /** Set by WuApp: where the journal is written. */
    @Volatile var app: Context? = null

    @Volatile private var inStall = false
    @Volatile private var lastWritten = 0L

    /** Pure rule, tested: write now? Late, the first time in this slow moment, and not too soon after the last. */
    fun shouldWrite(lastBeat: Long, now: Long, alreadyInStall: Boolean, lastWritten: Long): Boolean =
        now - lastBeat > LATE_MS && !alreadyInStall && (lastWritten == 0L || now - lastWritten >= EVERY_MS)

    /** From the watchdog's thread, each second ([now]: uptime). Never throws. */
    fun check(lastBeat: Long, now: Long) {
        runCatching {
            val late = now - lastBeat > LATE_MS
            if (!late) { inStall = false; return }
            val write = shouldWrite(lastBeat, now, inStall, lastWritten)
            inStall = true
            if (!write) return
            lastWritten = now
            val context = app ?: return
            CrashJournal.stall(context, Looper.getMainLooper().thread.stackTrace)
        }
    }
}
