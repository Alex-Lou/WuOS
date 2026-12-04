package app.wuos.system

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import app.wuos.home.Upcoming

/**
 * The phone's agenda (Google Agenda, Samsung Calendar…, whatever it syncs),
 * read only, on the phone: nothing is sent anywhere. Needs Android's
 * permission, asked when the Agenda widget is switched on.
 */
object Agenda {
    const val PERMISSION = Manifest.permission.READ_CALENDAR

    fun allowed(context: Context) = ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** The events of the visible calendars from yesterday to [days] days ahead (each occurrence of the repeating ones). */
    fun read(context: Context, days: Int = 30): List<Upcoming.Event> {
        if (!allowed(context)) return emptyList()
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            // From yesterday: an all-day event of today starts at midnight UTC.
            ContentUris.appendId(it, now - 86_400_000L)
            ContentUris.appendId(it, now + days * 86_400_000L)
        }.build()
        val columns = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
        )
        val visible = "${CalendarContract.Instances.VISIBLE} = 1"
        return runCatching {
            context.contentResolver.query(uri, columns, visible, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                buildList {
                    while (c.moveToNext() && size < 200) {
                        val calendar = c.getString(6).orEmpty().lowercase()
                        add(
                            Upcoming.Event(
                                id = c.getLong(0),
                                title = c.getString(1).orEmpty(),
                                begin = c.getLong(2),
                                end = c.getLong(3),
                                allDay = c.getInt(4) == 1,
                                color = c.getInt(5),
                                birthday = BIRTHDAYS.any { it in calendar },
                            ),
                        )
                    }
                }
            }
        }.getOrNull().orEmpty()
    }

    // ------------------------------------------------------------ writing (WuOS's Agenda)

    const val WRITE = Manifest.permission.WRITE_CALENDAR
    val BOTH = arrayOf(PERMISSION, WRITE)

    fun canWrite(context: Context) = allowed(context) && ContextCompat.checkSelfPermission(context, WRITE) == PackageManager.PERMISSION_GRANTED

    /** A calendar events can be added to. */
    data class Calendar(val id: Long, val name: String, val color: Int, val local: Boolean)

    private const val LOCAL_ACCOUNT = "WuOS"

    /** The calendars one can write to; WuOS's own (on the phone, no account) first, made if there is none. */
    fun calendars(context: Context): List<Calendar> {
        if (!canWrite(context)) return emptyList()
        fun read() = runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(
                    CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Calendars.CALENDAR_COLOR, CalendarContract.Calendars.ACCOUNT_TYPE,
                    CalendarContract.Calendars.ACCOUNT_NAME,
                ),
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR} AND ${CalendarContract.Calendars.VISIBLE} = 1",
                null, null,
            )?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val local = c.getString(3) == CalendarContract.ACCOUNT_TYPE_LOCAL && c.getString(4) == LOCAL_ACCOUNT
                        add(Calendar(c.getLong(0), c.getString(1).orEmpty(), c.getInt(2), local))
                    }
                }
            }
        }.getOrNull().orEmpty()
        var list = read()
        if (list.none { it.local }) { makeLocal(context); list = read() }
        return list.sortedByDescending { it.local }
    }

    /** « WuOS »: a calendar on the phone only (no Google, no account), Android's own kind for that. */
    private fun makeLocal(context: Context) = runCatching {
        val uri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT)
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        val v = android.content.ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, "wuos")
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, "WuOS")
            put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF22D3EE.toInt())
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, LOCAL_ACCOUNT)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, java.util.TimeZone.getDefault().id)
        }
        context.contentResolver.insert(uri, v)
    }

    /** A new event; all day: [begin] is that day (at midnight UTC, as Android wants). True if kept. */
    fun create(context: Context, calendar: Long, title: String, begin: Long, end: Long, allDay: Boolean, place: String): Boolean = runCatching {
        val v = android.content.ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendar)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DTSTART, begin)
            put(CalendarContract.Events.DTEND, end)
            put(CalendarContract.Events.ALL_DAY, if (allDay) 1 else 0)
            put(CalendarContract.Events.EVENT_TIMEZONE, if (allDay) "UTC" else java.util.TimeZone.getDefault().id)
            if (place.isNotBlank()) put(CalendarContract.Events.EVENT_LOCATION, place)
        }
        context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v) != null
    }.getOrDefault(false)

    /** The event (all its occurrences) removed. */
    fun delete(context: Context, eventId: Long): Boolean = runCatching {
        context.contentResolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId), null, null) > 0
    }.getOrDefault(false)

    /** The names a birthdays' calendar goes by (French, Spanish, English). */
    private val BIRTHDAYS = listOf("anniversaire", "cumpleaños", "birthday")

    /** The event in the phone's agenda app. */
    fun open(e: Upcoming.Event) = Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id))
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end)

    /** The phone's agenda app, at today. */
    fun openToday() = Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").also {
        ContentUris.appendId(it, System.currentTimeMillis())
    }.build())
}
