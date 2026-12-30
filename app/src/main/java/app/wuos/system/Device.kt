package app.wuos.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.view.inputmethod.InputMethodManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager

/** What the home screen reads from Android. Read only: WuOS changes nothing on the phone. */
object Device {
    /** The next alarm set by any alarm app (MemoClock included): when, and what opens it. */
    data class Alarm(val atMillis: Long, val show: PendingIntent?)

    fun nextAlarm(context: Context): Alarm? {
        val am = context.getSystemService(AlarmManager::class.java) ?: return null
        val next = am.nextAlarmClock ?: return null
        return Alarm(next.triggerTime, next.showIntent)
    }

    /** An alarm of MemoClock snoozed: when it rings again, how long the snooze lasts in total. */
    data class Snooze(val untilMillis: Long, val lengthMillis: Long)

    /** MemoClock's running snooze, or null (none, no MemoClock, or an older one). Slow-ish: off the main thread. */
    fun snooze(context: Context): Snooze? = runCatching {
        context.contentResolver.query(android.net.Uri.parse("content://app.memoclock.snooze/snooze"), null, null, null, null)?.use { c ->
            if (!c.moveToFirst() || c.getInt(c.getColumnIndexOrThrow("version")) != 1) return@use null
            Snooze(c.getLong(c.getColumnIndexOrThrow("until")), c.getLong(c.getColumnIndexOrThrow("length")))
        }
    }.getOrNull()

    /** Internal storage: used share, 0..1. */
    fun storageUsed(): Float {
        val s = StatFs(Environment.getDataDirectory().path)
        if (s.totalBytes <= 0) return 0f
        return 1f - s.availableBytes.toFloat() / s.totalBytes
    }

    /** Is WuOS the home screen right now? */
    fun isHome(context: Context): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.resolveActivity(home, 0)?.activityInfo?.packageName == context.packageName
    }

    /**
     * The name of the phone's own home screen (not WuOS, not Android's
     * "starting" one): the system's first, else any other. Null if there is none.
     */
    fun otherHomeName(context: Context): String? = otherHome(context)?.loadLabel(context.packageManager)?.toString()

    /** That home screen, to open it directly (rescue, crash screen); null if there is none. */
    fun otherHomeIntent(context: Context): Intent? = otherHome(context)?.let {
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .setClassName(it.activityInfo.packageName, it.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun otherHome(context: Context): android.content.pm.ResolveInfo? {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val others = context.packageManager.queryIntentActivities(home, 0)
            .filter { it.activityInfo.packageName != context.packageName && !it.activityInfo.name.endsWith("FallbackHome") }
        return others.firstOrNull { it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 } ?: others.firstOrNull()
    }

    /**
     * What to open to make WuOS the home screen: Android's own question
     * (Android 10+), or its home settings. Null when WuOS already is.
     */
    fun becomeHomeIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = context.getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                return roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
            }
        }
        return if (isHome(context)) null else Intent(Settings.ACTION_HOME_SETTINGS)
    }

    /** The phone's own call and SMS apps (whatever the brand), for the dock. Null if there is none. */
    fun defaultDialer(context: Context): String? = if (holds(context, "android.app.role.DIALER")) context.packageName else
        runCatching { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()

    /** Android's question « WuOS as the phone app? » (null if WuOS already is, or it cannot be asked). */
    fun becomeDialerIntent(context: Context): Intent? {
        if (defaultDialer(context) == context.packageName) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = context.getSystemService(RoleManager::class.java) ?: return null
            return if (roles.isRoleAvailable(RoleManager.ROLE_DIALER)) roles.createRequestRoleIntent(RoleManager.ROLE_DIALER) else null
        }
        @Suppress("DEPRECATION")
        return Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
    }

    /** Android's question « WuOS as the SMS app? » (null if WuOS already is). */
    fun becomeSmsIntent(context: Context): Intent? {
        if (defaultSms(context) == context.packageName) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = context.getSystemService(RoleManager::class.java) ?: return null
            return if (roles.isRoleAvailable(RoleManager.ROLE_SMS)) roles.createRequestRoleIntent(RoleManager.ROLE_SMS) else null
        }
        return Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
    }

    fun defaultSms(context: Context): String? = if (holds(context, "android.app.role.SMS")) context.packageName else
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()

    /**
     * WuOS holds this role (Android 10+), as Android itself decides it: asked first, the older questions (the name of
     * the default app) can answer nothing or late on some phones, and WuOS then took itself for a guest.
     */
    private fun holds(context: Context, role: String): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        runCatching { context.getSystemService(RoleManager::class.java)?.isRoleHeld(role) == true }.getOrDefault(false)

    /** The phone's camera app (whatever the brand), or null if there is none. */
    fun camera(context: Context): String? = runCatching {
        context.packageManager.resolveActivity(cameraIntent, 0)?.activityInfo?.packageName?.takeIf { it != "android" }
    }.getOrNull()

    /** Opens the camera, ready to take a photo (the phone's own camera, or the one chosen). */
    val cameraIntent get() = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)

    /** A call in progress or ringing (phone, WhatsApp, MemoChat…): no permission needed. */
    fun inCall(context: Context): Boolean {
        val mode = context.getSystemService(AudioManager::class.java)?.mode ?: return false
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE
    }

    /** The app that opens links, or null when Android asks each time. */
    fun browser(context: Context): String? = runCatching {
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")).addCategory(Intent.CATEGORY_BROWSABLE)
        context.packageManager.resolveActivity(link, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.takeIf { it != "android" }
    }.getOrNull()

    /** Android's "Applications par défaut" (browser, phone, SMS…). */
    val defaultAppsSettings get() = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)

    /** Where to choose the phone app again, said in words when nothing opens (or the wrong screen does). */
    const val DEFAULT_PHONE_PATH = "Paramètres › Applis › Applis par défaut › Téléphone"
    const val DEFAULT_SMS_PATH = "Paramètres › Applis › Applis par défaut › SMS"

    /**
     * Opens where the default phone app is chosen: Android's « Applis par
     * défaut », else Xiaomi's (HyperOS / MIUI, only if this phone has it), else
     * WuOS's app info, else Android's settings. False if nothing opened. Never throws.
     */
    fun openDefaultApps(context: Context): Boolean {
        // A maker's screen named by hand: only if this phone has it, and lets WuOS open it.
        fun found(intent: Intent) = runCatching { context.packageManager.resolveActivity(intent, 0)?.activityInfo?.exported == true }.getOrDefault(false)
        val xiaomi = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")
        val makers = if (!xiaomi) emptyList() else listOf(
            ComponentName("com.android.settings", "com.android.settings.Settings\$PreferredListSettingsActivity"),
            ComponentName("com.miui.securitycenter", "com.miui.appmanager.AppManagerMainActivity"),
        ).map { Intent().setComponent(it) }.filter { found(it) }
        val tries = listOf(defaultAppsSettings) + makers + listOf(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_SETTINGS),
        )
        // Started here (not through apps.Installed): this file is also built into WuPad, which has no apps package.
        return tries.any { runCatching { context.startActivity(Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false) }
    }

    /** May WuOS show over the other apps (plan B of the return on waking)? */
    fun canShowOver(context: Context) = Settings.canDrawOverlays(context)

    fun showOverSettings(context: Context) =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))

    /** Android's home settings: where to go back to the phone's original home screen. */
    val homeSettings get() = Intent(Settings.ACTION_HOME_SETTINGS)

    /** WuOS Clavier, as Android names it. */
    private fun keyboardId(context: Context) = ComponentName(context, app.wuos.keyboard.WuKeyboard::class.java).flattenToShortString()

    /** Is "WuOS Clavier" switched on in Android's keyboards (it can then be chosen)? */
    fun keyboardOn(context: Context): Boolean =
        context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList.orEmpty().any { it.id == keyboardId(context) }

    /** Is it the keyboard in use? */
    fun keyboardInUse(context: Context): Boolean =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) == keyboardId(context)

    /** What Android says of WuOS Clavier, to understand why it does not show. */
    fun keyboardReport(context: Context): String {
        val imm = context.getSystemService(InputMethodManager::class.java)
        val id = keyboardId(context)
        val known = imm?.inputMethodList.orEmpty().any { it.id == id }
        val enabled = imm?.enabledInputMethodList.orEmpty().map { it.id }
        val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        fun yes(b: Boolean) = if (b) "oui" else "non"
        return "Connu d'Android : ${yes(known)} · Activé : ${yes(id in enabled)}\n" +
            "Nom attendu : $id\nClaviers activés : ${enabled.joinToString()}\nEn service : $current"
    }

    /** The last error of WuOS Clavier, if it crashed (written by the keyboard itself). */
    fun keyboardCrash(context: Context): String? =
        java.io.File(context.filesDir, KEYBOARD_CRASH).takeIf { it.exists() }?.readText()

    const val KEYBOARD_CRASH = "keyboard-crash.txt"

    /** Android's list of keyboards, to switch WuOS Clavier on. */
    val keyboardSettings get() = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)

    /** Android's page of WuOS Clavier's languages (one, the other or both). */
    fun keyboardLanguages(context: Context) = Intent(Settings.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS)
        .putExtra(Settings.EXTRA_INPUT_METHOD_ID, keyboardId(context))
        .putExtra(Intent.EXTRA_TITLE, "Langues du clavier WuOS")

    /** Android's small "choose a keyboard" window. */
    fun chooseKeyboard(context: Context) {
        context.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }
}
