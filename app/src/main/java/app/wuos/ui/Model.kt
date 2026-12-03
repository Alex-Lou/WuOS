package app.wuos.ui

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.wuos.apps.Family
import app.wuos.apps.Installed
import app.wuos.home.AppInfo
import app.wuos.home.JsonStore
import app.wuos.home.Layout
import app.wuos.home.Prefs
import app.wuos.home.placeNew
import app.wuos.home.recordLaunch
import app.wuos.system.Device
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The single source of truth: the installed apps (from Android), the layout
 * and the settings (ours, saved on the phone). Screens read [apps], [layout]
 * and [prefs], and change them only through [update] and [updatePrefs].
 */
class WuModel(app: Application) : AndroidViewModel(app) {
    private val layoutStore = JsonStore(app, "layout.json", Layout.serializer())
    private val prefsStore = JsonStore(app, "prefs.json", Prefs.serializer())

    /** Saves one at a time, in order: the files always end up with the latest values. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val saving = Dispatchers.IO.limitedParallelism(1)

    var apps by mutableStateOf<List<AppInfo>>(emptyList())
        private set
    var layout by mutableStateOf(Layout())
        private set
    var prefs by mutableStateOf(Prefs())
        private set

    /** False until the apps, layout and settings are read (the splash covers that moment). */
    var ready by mutableStateOf(false)
        private set

    /** Apps installed, removed or updated while WuOS runs: read the list again. */
    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            intent.data?.schemeSpecificPart?.let(Installed::forgetIcon)
            refresh()
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(app, packages, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh()
    }

    override fun onCleared() {
        getApplication<Application>().unregisterReceiver(packages)
    }

    /** Reads the app list again and puts away the apps never seen before (all of them, the very first time). */
    fun refresh() {
        viewModelScope.launch {
            val first = !ready
            val installed = withContext(Dispatchers.IO) { Installed.load(getApplication()) }
            if (first) {
                withContext(Dispatchers.IO) { layoutStore.load() to prefsStore.load() }.let { (l, p) ->
                    if (l != null) layout = l
                    if (p != null) prefs = p
                    Wu.palette = Palettes.of(prefs.theme)
                }
            }
            apps = installed
            update(placeNew(layout, installed, Family.packages, prefs.dockSize, firstDock()))
            ready = true
        }
    }

    /** The dock of a first start: the phone's call and SMS apps, MemoChat, MemoCat, then our other apps. */
    private fun firstDock(): List<String> {
        val app = getApplication<Application>()
        return listOfNotNull(Device.defaultDialer(app), Device.defaultSms(app), Family.MESSENGER, Family.SOCIAL) + Family.packages
    }

    fun update(next: Layout) {
        if (next == layout) return
        layout = next
        viewModelScope.launch(saving) { layoutStore.save(next) }
    }

    fun updatePrefs(next: Prefs) {
        if (next == prefs) return
        prefs = next
        Wu.palette = Palettes.of(next.theme)
        viewModelScope.launch(saving) { prefsStore.save(next) }
    }

    /** Opens the app and counts it for "Souvent utilisées". False if it could not be opened. */
    fun open(context: Context, pkg: String): Boolean =
        Installed.launch(context, pkg).also { if (it) update(recordLaunch(layout, pkg)) }

    fun isInstalled(pkg: String?) = pkg != null && apps.any { it.pkg == pkg }
}
