package app.wuos

import android.app.Application
import android.os.Build
import android.util.Log
import android.webkit.WebView
import app.wuos.dash.Journal
import java.io.File

/**
 * WuOS starting (its screens, its call and SMS services; its keyboard and
 * the Claude bubble each in a process of their own): a crash is written
 * to Dash's journal, after the safety net ([app.wuos.system.Safety]).
 */
class WuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val process = processName()
        val bubble = process.endsWith(":bubble")
        // Two processes may not share one WebView folder (Dessins in WuOS, claude.ai in the bubble).
        if (bubble && Build.VERSION.SDK_INT >= 28) runCatching { WebView.setDataDirectorySuffix("bubble") }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // The bubble's process: only the bubble goes off. WuOS's own: extras off, rescue after two.
            // The keyboard's: the journal only (WuOS itself is fine).
            runCatching {
                when {
                    bubble -> app.wuos.system.Safety.pauseBubble(this)
                    ':' !in process -> app.wuos.system.Safety.crashed(this)
                }
            }
            runCatching { Journal.error(this, "Plantage", "$process ${thread.name} : " + Log.getStackTraceString(error).take(1500)) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun processName(): String =
        if (Build.VERSION.SDK_INT >= 28) getProcessName()
        else runCatching { File("/proc/self/cmdline").readText().trim('\u0000', ' ') }.getOrDefault(packageName)
}
