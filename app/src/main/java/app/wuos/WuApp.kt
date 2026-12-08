package app.wuos

import android.app.Application
import android.os.Build
import android.util.Log
import app.wuos.apps.StoreHost
import app.wuos.apps.WuOsStore
import app.wuos.dash.Journal
import java.io.File

/**
 * WuOS starting (its screens, its call and SMS services; its keyboard and
 * its password filler each in a process of their own): a crash is written
 * to Dash's journal, after the safety net ([app.wuos.system.Safety]).
 * Every process first writes it to the health journal
 * ([app.wuos.system.CrashJournal], Réglages › « Journal de santé »). The
 * main process also, once per start and off the screen's thread, adds the
 * exits Android tells about and checks that its settings still read
 * ([app.wuos.system.StoreCheck]). It is also Wu Store's host ([StoreHost]):
 * the night's updates find there what is WuOS's own.
 */
class WuApp : Application(), StoreHost by WuOsStore {
    override fun onCreate() {
        super.onCreate()
        val process = processName()
        val main = ':' !in process
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // First, in every process: the health journal (synchronous, never throws).
            app.wuos.system.CrashJournal.crash(this, process, thread, error, frozen = error is app.wuos.system.Watchdog.Frozen)
            // WuOS's own: extras off, rescue after two. The keyboard's and the filler's: the journal, then Android.
            runCatching { if (main) app.wuos.system.Safety.crashed(this) }
            runCatching { Journal.error(this, "Plantage", "$process ${thread.name} : " + app.wuos.system.CrashJournal.trim(Log.getStackTraceString(error)).take(3000)) }
            if (!main) {
                previous?.uncaughtException(thread, error)
                return@setDefaultUncaughtExceptionHandler
            }
            // WuOS itself: straight back to Android's own home (a notification says why, and brings
            // WuOS back), else its crash screen; then it ends here, at once: nothing left stuck.
            runCatching { app.wuos.system.CrashActivity.save(this, process, thread, error) }
            val frozen = error is app.wuos.system.Watchdog.Frozen
            val back = runCatching { app.wuos.system.Safety.backToAndroid(this, frozen) }.getOrDefault(false)
            if (back || app.wuos.system.CrashActivity.show(this, process, thread, error)) end()
            else previous?.uncaughtException(thread, error)
        }
        if (main) health()
    }

    /** Once per start of the main process, in the background, at low priority: nothing here may slow the home. */
    private fun health() {
        app.wuos.system.Stall.app = this
        runCatching {
            Thread({
                runCatching { app.wuos.system.StoreCheck.run(this) }
                runCatching { app.wuos.system.CrashJournal.readExits(this) }
                runCatching { app.wuos.system.HealthBadge.refresh(this) }
            }, "wuos-health").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        }
    }

    private fun end() {
        android.os.Process.killProcess(android.os.Process.myPid())
        kotlin.system.exitProcess(10)
    }

    private fun processName(): String =
        if (Build.VERSION.SDK_INT >= 28) getProcessName()
        else runCatching { File("/proc/self/cmdline").readText().trim('\u0000', ' ') }.getOrDefault(packageName)
}
