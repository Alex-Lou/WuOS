package app.wuos.panel

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Calendar

/**
 * Écran nuit's hours (e.g. 22:00 to 07:00). Inexact alarms (no « alarmes
 * exactes » permission to ask): it may come on a few minutes late. WuOS has no
 * boot receiver, so after a restart of the phone the alarms are set again
 * only when WuOS next opens ([MainActivity] calls [arm]).
 */
object NightSchedule {
    private const val DAY = 24 * 60

    /** On at [now] (minutes since midnight) between [from] and [to]; crossing midnight is fine; from == to: never. */
    fun isOn(now: Int, from: Int, to: Int): Boolean = when {
        from == to -> false
        from < to -> now in from until to
        else -> now >= from || now < to
    }

    /** In how many minutes the next change comes (1..1440), and whether it switches on. */
    fun next(now: Int, from: Int, to: Int): Pair<Int, Boolean> {
        fun until(t: Int): Int {
            val m = ((t - now) % DAY + DAY) % DAY
            return if (m == 0) DAY else m
        }
        val on = until(from)
        val off = until(to)
        return if (on <= off) on to true else off to false
    }

    /** « 22:00 ». */
    fun label(minutes: Int): String = "%02d:%02d".format(minutes / 60 % 24, minutes % 60)

    /** The next change set (or none, if the schedule is off). */
    fun arm(context: Context) = runCatching {
        val app = context.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return@runCatching
        val p = ToolsState.prefs(app)
        am.cancel(intent(app, false))
        am.cancel(intent(app, true))
        if (!p.nightScheduled || p.nightFrom == p.nightTo) return@runCatching
        val cal = Calendar.getInstance()
        val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val (inMinutes, on) = next(now, p.nightFrom, p.nightTo)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.MINUTE, inMinutes)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, intent(app, on))
    }

    /** Right now, as the hours say (when the schedule is switched on or its hours change). */
    fun applyNow(context: Context) {
        val p = ToolsState.prefs(context)
        if (!p.nightScheduled) return
        val cal = Calendar.getInstance()
        ToolsState.setNight(context, isOn(cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE), p.nightFrom, p.nightTo))
    }

    private fun intent(context: Context, on: Boolean): PendingIntent = PendingIntent.getBroadcast(
        context, if (on) 1 else 0,
        Intent(context, NightAlarm::class.java).putExtra(NightAlarm.ON, on),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** The hour has come: Écran nuit on or off, and the next change set. */
class NightAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runCatching {
            if (ToolsState.prefs(context).nightScheduled) ToolsState.setNight(context, intent.getBooleanExtra(ON, false))
        }
        NightSchedule.arm(context)
    }

    companion object {
        const val ON = "on"
    }
}
