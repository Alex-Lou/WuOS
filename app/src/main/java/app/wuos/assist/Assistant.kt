package app.wuos.assist

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import app.wuos.MainActivity
import app.wuos.apps.Installed

/**
 * « Assistant WuOS »: what the long press on Android's home button (or the assist gesture)
 * opens, once WuOS is chosen as « Assistant numérique par défaut » ([AssistActivity]).
 *
 * What makes WuOS eligible (checked in AOSP, PermissionController's AssistantRoleBehavior and
 * VoiceInteractionManagerService): an app qualifies for the assistant role either with a full
 * VoiceInteractionService, or with an exported activity answering android.intent.action.ASSIST
 * (DEFAULT category). When such an app is chosen, Android writes that activity as the assistant
 * and starts it on the long press. So WuOS needs no voice service at all, only that activity.
 * The role is « requestable=false » in Android's roles.xml: an app cannot ask for it with
 * Android's usual question, the person picks it in Android's settings.
 */
object Assistant {
    /** A WuOS screen that lives inside the home (Téléphone, Contacts…), to open once the home is in front. */
    @Volatile private var pending: String? = null

    /** Is WuOS the phone's assistant? */
    fun isDefault(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
        } else {
            // Before Android 10, the choice is this setting (« package/activity »).
            Settings.Secure.getString(context.contentResolver, "assistant")?.startsWith(context.packageName + "/") == true
        }
    }.getOrDefault(false)

    /**
     * Android's own question, if this phone lets an app ask (stock Android does not: the role is
     * not requestable, its window closes at once). Null when it surely cannot be asked.
     */
    fun requestIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            val roles = context.getSystemService(RoleManager::class.java) ?: return null
            if (roles.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) roles.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT) else null
        }.getOrNull()
    }

    /** Android's page where the assistant is chosen (or the closest one this phone has), with a word of what to do. */
    fun openSettings(context: Context) {
        val opened = Installed.start(context, Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) ||
            Installed.start(context, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) ||
            Installed.start(context, Intent(Settings.ACTION_SETTINGS))
        if (opened) Toast.makeText(context, "Choisis « WuOS » dans « Assistant numérique par défaut ».", Toast.LENGTH_LONG).show()
    }

    /** Opens [pkg], a screen inside the home: the home comes to the front and opens it (see MainActivity.onResume). */
    fun openInHome(context: Context, pkg: String): Boolean {
        pending = pkg
        return Installed.start(context, Intent(context, MainActivity::class.java)).also { if (!it) pending = null }
    }

    /** The screen the assistant asked for, once (null if none). */
    fun takePending(): String? = pending.also { pending = null }
}
