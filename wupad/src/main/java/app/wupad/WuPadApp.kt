package app.wupad

import android.app.Application
import android.os.Build
import app.wuos.system.CrashJournal

/**
 * WuPad starting (its screen, and its keyboard in a process of its own): a
 * crash is first written to filesDir/crashes/ ([CrashJournal], on the phone
 * only), then Android handles it as before.
 */
class WuPadApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val process = if (Build.VERSION.SDK_INT >= 28) getProcessName() else packageName
        CrashJournal.install(this, process)
    }
}
