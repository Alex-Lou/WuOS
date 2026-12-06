package app.wuos

import android.app.Application
import android.os.Build
import android.util.Log
import app.wuos.dash.Journal
import java.io.File

/**
 * WuOS starting (its screens, its call and SMS services; its keyboard and
 * its password filler each in a process of their own): a crash is written
 * to Dash's journal, after the safety net ([app.wuos.system.Safety]).
 */
class WuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val process = processName()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // WuOS's own: extras off, rescue after two. The keyboard's and the filler's: the journal, then Android.
            val main = ':' !in process
            runCatching { if (main) app.wuos.system.Safety.crashed(this) }
            runCatching { Journal.error(this, "Plantage", "$process ${thread.name} : " + Log.getStackTraceString(error).take(1500)) }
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
    }

    private fun end() {
        android.os.Process.killProcess(android.os.Process.myPid())
        kotlin.system.exitProcess(10)
    }

    private fun processName(): String =
        if (Build.VERSION.SDK_INT >= 28) getProcessName()
        else runCatching { File("/proc/self/cmdline").readText().trim('\u0000', ' ') }.getOrDefault(packageName)
}
