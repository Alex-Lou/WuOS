package app.wuos.system

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.CalendarContract
import app.wuos.R
import app.wuos.home.AgendaMonth
import java.time.ZoneId

/**
 * The Agenda's reminders, shown by WuOS itself: Android's calendar says « it is
 * time » (EVENT_REMINDER) to every agenda app; WuOS reads which reminders are due,
 * shows them, and marks them shown. « Plus tard » shows it again 10 minutes later.
 */
object AgendaAlerts {
    const val CHANNEL = "agenda"
    /** Only in reminders posted by an older WuOS (to the home): theirs now open the Agenda's window. */
    const val EXTRA_OPEN = "app.wuos.extra.OPEN_AGENDA"
    private const val SNOOZE = "app.wuos.agenda.SNOOZE"
    private const val AGAIN = "app.wuos.agenda.AGAIN"
    private const val EXTRA_EVENT = "event"
    private const val EXTRA_BEGIN = "begin"
    private const val EXTRA_END = "end"
    private const val EXTRA_ALL_DAY = "allDay"
    private const val EXTRA_TITLE = "title"
    private const val EXTRA_PLACE = "place"
    private const val SNOOZE_MINUTES = 10

    /** One reminder to show. */
    data class Due(val event: Long, val title: String, val place: String, val begin: Long, val end: Long, val allDay: Boolean)

    private fun allowed(context: Context) =
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun manager(context: Context): NotificationManager? = context.getSystemService(NotificationManager::class.java)?.also { m ->
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(NotificationChannel(CHANNEL, "Rappels de l'agenda", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun id(d: Due) = 7000 + ((d.event * 31 + d.begin / 60_000) % 100_000).toInt().let { if (it < 0) -it else it }

    /** The reminders due now (not shown yet), marked shown. */
    fun takeDue(context: Context): List<Due> {
        if (!Agenda.canWrite(context)) return emptyList()
        val now = System.currentTimeMillis()
        val r = context.contentResolver
        val where = "${CalendarContract.CalendarAlerts.STATE} = ${CalendarContract.CalendarAlerts.STATE_SCHEDULED} AND ${CalendarContract.CalendarAlerts.ALARM_TIME} <= ?"
        val due = runCatching {
            r.query(
                CalendarContract.CalendarAlerts.CONTENT_URI,
                arrayOf(
                    CalendarContract.CalendarAlerts.EVENT_ID, CalendarContract.CalendarAlerts.TITLE, CalendarContract.CalendarAlerts.EVENT_LOCATION,
                    CalendarContract.CalendarAlerts.BEGIN, CalendarContract.CalendarAlerts.END, CalendarContract.CalendarAlerts.ALL_DAY,
                ),
                where, arrayOf(now.toString()), "${CalendarContract.CalendarAlerts.BEGIN} ASC",
            )?.use { c ->
                buildList { while (c.moveToNext()) add(Due(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getLong(3), c.getLong(4), c.getInt(5) == 1)) }
            }
        }.getOrNull().orEmpty()
        // Shown: Android does not ring them again (another agenda app finds them shown too).
        runCatching { r.update(CalendarContract.CalendarAlerts.CONTENT_URI, ContentValues().apply { put(CalendarContract.CalendarAlerts.STATE, CalendarContract.CalendarAlerts.STATE_FIRED) }, where, arrayOf(now.toString())) }
        // One event with two reminders at once: shown once.
        return due.distinctBy { it.event to it.begin }
    }

    fun show(context: Context, d: Due) {
        if (!allowed(context)) return
        val m = manager(context) ?: return
        val zone = ZoneId.systemDefault()
        val open = PendingIntent.getActivity(
            // The Agenda's own window (its entry in the recent apps).
            context, id(d), app.wuos.OwnAppActivity.intent(context, app.wuos.apps.OwnApp.AGENDA),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val later = PendingIntent.getBroadcast(
            context, id(d), Intent(context, AgendaActionReceiver::class.java).setAction(SNOOZE).also { put(it, d) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(AgendaMonth.alertTitle(d.title, d.begin, d.allDay, System.currentTimeMillis(), zone))
            .setContentText(AgendaMonth.alertText(d.begin, d.end, d.allDay, d.place, zone))
            .setCategory(Notification.CATEGORY_EVENT)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Ouvrir", open).build())
            .addAction(Notification.Action.Builder(null, "Plus tard ($SNOOZE_MINUTES min)", later).build())
            .build()
        runCatching { m.notify(id(d), n) }
    }

    private fun put(i: Intent, d: Due) {
        i.putExtra(EXTRA_EVENT, d.event).putExtra(EXTRA_TITLE, d.title).putExtra(EXTRA_PLACE, d.place)
            .putExtra(EXTRA_BEGIN, d.begin).putExtra(EXTRA_END, d.end).putExtra(EXTRA_ALL_DAY, d.allDay)
    }

    private fun due(i: Intent) = Due(
        i.getLongExtra(EXTRA_EVENT, 0), i.getStringExtra(EXTRA_TITLE).orEmpty(), i.getStringExtra(EXTRA_PLACE).orEmpty(),
        i.getLongExtra(EXTRA_BEGIN, 0), i.getLongExtra(EXTRA_END, 0), i.getBooleanExtra(EXTRA_ALL_DAY, false),
    )

    /** « Plus tard »: gone now, back in 10 minutes (Android may let it slip a little while the phone sleeps). */
    internal fun snooze(context: Context, i: Intent) {
        val d = due(i)
        manager(context)?.cancel(id(d))
        val again = PendingIntent.getBroadcast(
            context, id(d), Intent(context, AgendaActionReceiver::class.java).setAction(AGAIN).also { put(it, d) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        context.getSystemService(AlarmManager::class.java)
            ?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L, again)
    }

    internal fun again(context: Context, i: Intent) = show(context, due(i))

    internal fun isSnooze(action: String?) = action == SNOOZE
    internal fun isAgain(action: String?) = action == AGAIN
}

/** Android's calendar: a reminder is due. */
class AgendaReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != CalendarContract.ACTION_EVENT_REMINDER) return
        val done = goAsync()
        Thread {
            try { AgendaAlerts.takeDue(context).forEach { AgendaAlerts.show(context, it) } } catch (_: Exception) {} finally { done.finish() }
        }.start()
    }
}

/** « Plus tard » on a reminder, and its return. */
class AgendaActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when {
            AgendaAlerts.isSnooze(intent.action) -> AgendaAlerts.snooze(context, intent)
            AgendaAlerts.isAgain(intent.action) -> AgendaAlerts.again(context, intent)
        }
    }
}
