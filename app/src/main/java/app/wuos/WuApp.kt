package app.wuos

import android.app.Application
import android.util.Log
import app.wuos.dash.Journal

/** WuOS starting (its screens, its call and SMS services, its keyboard): a crash is written to Dash's journal first. */
class WuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // First the safety net (extras off, rescue after two crashes), then the journal.
            runCatching { app.wuos.system.Safety.crashed(this) }
            runCatching { Journal.error(this, "Plantage", "${thread.name} : " + Log.getStackTraceString(error).take(1500)) }
            previous?.uncaughtException(thread, error)
        }
    }
}
