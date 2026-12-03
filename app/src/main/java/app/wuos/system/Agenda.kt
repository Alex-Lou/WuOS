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
