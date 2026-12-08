package app.wuos.system

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * WuOS frozen (its screen no longer answering, without crashing): the main
 * thread beats every second while WuOS's screen is in front; a thread of its
 * own watches. No beat for [LIMIT_MS]: WuOS is taken as crashed ([Frozen],
 * through the same safety net: Android's own home, the notification, rescue
 * after two). Only while in front ([start]/[stop] on resume/pause), on uptime
 * (deep sleep does not count): a phone put away never trips it.
 */
object Watchdog {
    /** Ten seconds: twice Android's own « ne répond pas » wait, never a slow screen taken for a frozen one. */
    const val LIMIT_MS = 10_000L

    class Frozen : RuntimeException("WuOS ne répondait plus depuis ${LIMIT_MS / 1000} s (écran figé)")

    private val main by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var beat = 0L
    @Volatile private var watching: Thread? = null

    private val tick = object : Runnable {
        override fun run() {
            beat = SystemClock.uptimeMillis()
            if (watching != null) main.postDelayed(this, 1000)
        }
    }

    /** Pure rule, tested: frozen if the last beat is older than [LIMIT_MS]. */
    fun frozen(lastBeat: Long, now: Long) = now - lastBeat > LIMIT_MS

    /** The home and WuOS's own apps each in their window: watched while any of them is in front ([who]: which one). */
    private val shown = OnScreen()

    fun start(who: String) {
        shown.take(who)
        if (watching != null) return
        beat = SystemClock.uptimeMillis()
        val t = Thread({
            while (watching === Thread.currentThread()) {
                try { Thread.sleep(1000) } catch (e: InterruptedException) { return@Thread }
                if (watching !== Thread.currentThread()) return@Thread
                // Slow but not frozen yet: noted once in the health journal (Stall).
                Stall.check(beat, SystemClock.uptimeMillis())
                if (frozen(beat, SystemClock.uptimeMillis())) {
                    watching = null
                    // Through WuOS's crash handler (WuApp): the report, Android's home, the notification, the end.
                    val error = Frozen().apply { stackTrace = Looper.getMainLooper().thread.stackTrace }
                    Thread.getDefaultUncaughtExceptionHandler()?.uncaughtException(Looper.getMainLooper().thread, error)
                    return@Thread
                }
            }
        }, "wuos-watchdog")
        t.isDaemon = true
        watching = t
        t.start()
        main.post(tick)
    }

    /** [who] leaves the screen: the watch stops, unless another of WuOS's windows came in front meanwhile. */
    fun stop(who: String) {
        if (!shown.leave(who)) return
        watching?.interrupt()
        watching = null
        main.removeCallbacks(tick)
    }
}
