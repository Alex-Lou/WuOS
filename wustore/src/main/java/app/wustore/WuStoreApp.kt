package app.wustore

import android.app.Application
import android.os.Build
import app.wuos.apps.StoreHost
import app.wuos.system.CrashJournal

/**
 * Wu Store starting: a crash is first written to filesDir/crashes/ ([CrashJournal],
 * on the phone only), then Android handles it as before. It is the store's host
 * ([StoreHost]): the night's updates find there what is Wu Store's own.
 */
class WuStoreApp : Application(), StoreHost by WuStoreSide {
    override fun onCreate() {
        super.onCreate()
        val process = if (Build.VERSION.SDK_INT >= 28) getProcessName() else packageName
        runCatching { CrashJournal.install(this, process) }
    }
}
