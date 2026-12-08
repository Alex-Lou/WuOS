package app.wuos.apps

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * « Arrêter » an app from WuOS, honestly. Only Android may really stop
 * another app (« Forcer l'arrêt »: a permission of the system alone). What
 * an ordinary app like WuOS can do:
 * - one of WuOS's own windows (Mail, Agenda…): close it, and its entry in the recent apps;
 * - up to Android 13: ask Android to end the app's processes left in the
 *   background (KILL_BACKGROUND_PROCESSES), a light stop: the app may start again by itself;
 * - Android 14 and later: nothing (Android ignores that request for other apps).
 * The rest is Android's page for the app, one touch away.
 */
object AppStop {
    enum class Outcome { WINDOW_CLOSED, NOT_OPEN, LIGHT, ANDROID_ONLY }

    /** The phone's core: stopping one would break calls, the screen or Android itself. */
    val CRITICAL = setOf(
        "android", "com.android.systemui", "com.android.phone", "com.android.server.telecom",
        "com.android.settings", "com.android.shell", "com.android.bluetooth", "com.android.nfc",
        "com.android.providers.settings", "com.android.providers.telephony", "com.android.networkstack",
        "com.google.android.gms", "com.google.android.gsf", "com.miui.securitycenter", "com.miui.home",
    )

    /**
     * Whether « Arrêter » shows for [pkg]: never for WuOS itself, its screens
     * that live inside the home, an app not (or no longer) installed, nor the
     * phone's core ([persistent]: kept running by Android; [CRITICAL]).
     */
    fun canStop(pkg: String, self: String, installed: Boolean, persistent: Boolean): Boolean = when {
        pkg == self -> false
        OwnApp.ofPkg(pkg) != null -> true // a window of its own: it closes
        pkg in Family.ownScreens -> false // inside the home: it is WuOS
        !installed || persistent -> false
        else -> pkg !in CRITICAL
    }

    /** Android ignores an app's request to end another app's processes from Android 14 on. */
    fun canEndOthers(sdk: Int): Boolean = sdk < 34

    /** One line on what was done, and what is left to Android. */
    fun said(outcome: Outcome, label: String): String = when (outcome) {
        Outcome.WINDOW_CLOSED -> "$label est fermée."
        Outcome.NOT_OPEN -> "$label n'était pas ouverte."
        Outcome.LIGHT -> "Arrêt léger : Android a fermé ce qui tournait en arrière-plan. Pour un arrêt complet : « Forcer l'arrêt (Android) »."
        Outcome.ANDROID_ONLY -> "Android ne laisse aucune appli en arrêter une autre. Pour l'arrêter : « Forcer l'arrêt (Android) »."
    }

    /** Does what WuOS may for [pkg] (see above). Never throws. */
    fun stop(context: Context, pkg: String): Outcome {
        val am = context.getSystemService(ActivityManager::class.java)
        OwnApp.ofPkg(pkg)?.let { own ->
            val tasks = runCatching { am?.appTasks.orEmpty().filter { it.taskInfo.baseIntent.data?.toString() == own.uri } }.getOrDefault(emptyList())
            tasks.forEach { runCatching { it.finishAndRemoveTask() } }
            return if (tasks.isEmpty()) Outcome.NOT_OPEN else Outcome.WINDOW_CLOSED
        }
        if (!canEndOthers(Build.VERSION.SDK_INT)) return Outcome.ANDROID_ONLY
        return if (runCatching { am?.killBackgroundProcesses(pkg) }.isSuccess && am != null) Outcome.LIGHT else Outcome.ANDROID_ONLY
    }
}
