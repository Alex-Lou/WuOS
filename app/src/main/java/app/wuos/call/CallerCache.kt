package app.wuos.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import java.util.concurrent.ConcurrentHashMap

/** Who is calling: the contact's name and photo for a number (read off the main thread, kept for the call). */
object CallerCache {
    data class Caller(val name: String?, val photo: String?)

    private val known = ConcurrentHashMap<String, Caller>()

    fun name(number: String): String? = known[number]?.name
    fun get(number: String): Caller? = known[number]

    fun lookup(context: Context, number: String): Caller {
        known[number]?.let { return it }
        val found = if (number.isBlank() || context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) Caller(null, null)
        else runCatching {
            context.contentResolver.query(
                Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_URI), null, null, null,
            )?.use { c -> if (c.moveToFirst()) Caller(c.getString(0), c.getString(1)) else null }
        }.getOrNull() ?: Caller(null, null)
        known[number] = found
        return found
    }
}
