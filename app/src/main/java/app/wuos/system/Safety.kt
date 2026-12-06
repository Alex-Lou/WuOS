package app.wuos.system

import android.annotation.SuppressLint
import android.content.Context
import java.io.File

/**
 * WuOS's safety net, so a crash never leaves the phone unusable:
 * - any crash switches the extras over other apps (the Claude bubble) off
 *   until they are switched on again in Réglages;
 * - two crashes within [WINDOW_MS] put WuOS in rescue: the Home button
 *   opens Android's own home screen, WuOS's icon a rescue screen
 *   (« Relancer WuOS »), until it is asked for again or a newer build comes.
 * Written with commit(): the process is about to die.
 */
object Safety {
    private const val WINDOW_MS = 5 * 60_000L
    private const val CRASHES = 2

    private fun store(context: Context) = context.getSharedPreferences("safety", Context.MODE_PRIVATE)

    /** Pure rule, tested: [times] the crashes (ms), [now]: rescue if enough are recent. */
    fun tooMany(times: List<Long>, now: Long): Boolean = times.count { now - it in 0..WINDOW_MS } >= CRASHES

    @SuppressLint("ApplySharedPref")
    fun crashed(context: Context) {
        val s = store(context)
        val now = System.currentTimeMillis()
        val times = (s.getString("crashes", "") ?: "").split(',').mapNotNull { it.toLongOrNull() }.filter { now - it in 0..WINDOW_MS } + now
        val e = s.edit().putString("crashes", times.joinToString(","))
        if (tooMany(times, now)) e.putBoolean("rescue", true)
        e.commit()
    }

    fun inRescue(context: Context) = store(context).getBoolean("rescue", false)

    /** « Relancer WuOS », or a newer build: a fresh start. */
    fun clear(context: Context) = store(context).edit().remove("crashes").remove("rescue").apply()

    /**
     * WuOS stopped (a crash, or frozen): Android's own home screen opened at
     * once, and a notification « WuOS a planté » (a touch: the report, and
     * « Relancer WuOS »). Plain Android only, nothing of WuOS's screens: it
     * runs while WuOS is going down. False when the phone has no other home
     * (then the crash screen shows instead).
     */
    fun backToAndroid(context: Context, frozen: Boolean): Boolean {
        val home = Device.otherHomeIntent(context) ?: return false
        if (runCatching { context.startActivity(home) }.isFailure) return false
        runCatching {
            val m = context.getSystemService(android.app.NotificationManager::class.java) ?: return@runCatching
            if (m.getNotificationChannel(CHANNEL) == null) {
                m.createNotificationChannel(android.app.NotificationChannel(CHANNEL, "Filet de sauvetage", android.app.NotificationManager.IMPORTANCE_HIGH))
            }
            val open = android.content.Intent(context, CrashActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            val tap = android.app.PendingIntent.getActivity(context, 7, open, android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
            val rescue = inRescue(context)
            val text = when {
                rescue -> "Tu es sur Android. WuOS se met de côté jusqu'à ce que tu le relances (touche ici)."
                frozen -> "WuOS ne répondait plus : tu es revenue sur Android. Touche pour le relancer."
                else -> "Tu es revenue sur Android. Touche pour relancer WuOS ou voir ce qui s'est passé."
            }
            m.notify(
                NOTE,
                android.app.Notification.Builder(context, CHANNEL)
                    .setSmallIcon(app.wuos.R.drawable.ic_launcher_monochrome)
                    .setContentTitle(if (frozen) "WuOS s'est figé" else "WuOS a planté")
                    .setContentText(text).setStyle(android.app.Notification.BigTextStyle().bigText(text))
                    .setContentIntent(tap).setAutoCancel(true).build(),
            )
        }
        return true
    }

    private const val CHANNEL = "wuos_safety"
    private const val NOTE = 4401

    /** First start of [build]: out of rescue (written at once, so a build that crashes early still counts). */
    fun newBuild(context: Context, build: Int) {
        val s = store(context)
        if (s.getInt("build", 0) != build) s.edit().remove("crashes").remove("rescue").putInt("build", build).apply()
    }
}
