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
import app.wuos.home.Layout
import app.wuos.home.LayoutStore
import app.wuos.home.seedLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The single source of truth: the installed apps (from Android) and the
 * layout (ours, saved on the phone). Screens read [apps] and [layout] and
 * change the layout only through [update].
 */
class WuModel(app: Application) : AndroidViewModel(app) {
    private val store = LayoutStore(app)

    /** Saves one at a time, in order: the file always ends up with the latest layout. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val saving = Dispatchers.IO.limitedParallelism(1)

    var apps by mutableStateOf<List<AppInfo>>(emptyList())
        private set
    var layout by mutableStateOf(Layout())
        private set

    /** False until the apps and the layout are read (the splash covers that moment). */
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

    fun refresh() {
        viewModelScope.launch {
            val first = !ready
            val (installed, saved) = withContext(Dispatchers.IO) {
                Installed.load(getApplication()) to (if (first) store.load() else null)
            }
            apps = installed
            if (first) {
                // The very first launch sorts the apps into suggested drawers; afterwards, the saved layout rules.
                if (saved != null) layout = saved else update(seedLayout(installed, Family.packages))
                ready = true
            }
        }
    }

    fun update(next: Layout) {
        if (next == layout) return
        layout = next
        viewModelScope.launch(saving) { store.save(next) }
    }

    fun isInstalled(pkg: String?) = pkg != null && apps.any { it.pkg == pkg }
}
