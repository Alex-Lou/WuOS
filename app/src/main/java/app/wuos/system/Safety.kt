package app.wuos.system

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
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
        pauseBubble(context)
    }

    /** The bubble's own process crashed: only the bubble goes off; WuOS goes on. */
    fun pauseBubble(context: Context) { runCatching { paused(context).createNewFile() } }

    // A file, not preferences: the bubble runs in a process of its own, and both must see it at once.
    private fun paused(context: Context) = File(context.filesDir, "bubble_paused")

    fun inRescue(context: Context) = store(context).getBoolean("rescue", false)

    /** « Relancer WuOS », or a newer build: a fresh start. */
    fun clear(context: Context) = store(context).edit().remove("crashes").remove("rescue").apply()

    /** First start of [build]: out of rescue (written at once, so a build that crashes early still counts). */
    fun newBuild(context: Context, build: Int) {
        val s = store(context)
        if (s.getInt("build", 0) != build) s.edit().remove("crashes").remove("rescue").putInt("build", build).apply()
    }

    /** Switched off by a crash, until switched on again. */
    fun bubblePaused(context: Context) = paused(context).exists()

    fun resumeBubble(context: Context) { runCatching { paused(context).delete() } }

    /** Android's own home screen (the system's first), to open it directly; null if there is none. */
    fun otherHome(context: Context): Intent? {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val others = context.packageManager.queryIntentActivities(home, 0)
            .filter { it.activityInfo.packageName != context.packageName && !it.activityInfo.name.endsWith("FallbackHome") }
        val pick = others.firstOrNull { it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 } ?: others.firstOrNull() ?: return null
        return Intent(home).setClassName(pick.activityInfo.packageName, pick.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
