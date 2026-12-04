package app.wuos.phone

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.RingtoneManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.telecom.TelecomManager
import java.io.ByteArrayOutputStream

/**
 * What WuOS changes in the phone's contacts (with the « write contacts »
 * permission, asked the first time): delete one, its photo, its ringtone.
 * Its name and numbers are changed in Android's own editor. Blocking a
 * number is Android's (only the phone's default call app may): WuOS copies
 * the number and opens Android's « blocked numbers ». Each returns false
 * when Android refused; nothing leaves the phone.
 */
object ContactWrite {
    const val PERMISSION = Manifest.permission.WRITE_CONTACTS

    private fun contactUri(id: Long) = ContentUris.withAppendedId(Contacts.CONTENT_URI, id)

    /** Deletes the contact (from the phone, and from the account it is synced with, as Android does). */
    fun delete(context: Context, id: Long): Boolean =
        runCatching { context.contentResolver.delete(contactUri(id), null, null) > 0 }.getOrDefault(false)

    /** Its ringtone now (null: the phone's own). */
    fun ringtone(context: Context, id: Long): Uri? = runCatching {
        context.contentResolver.query(contactUri(id), arrayOf(Contacts.CUSTOM_RINGTONE), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let(Uri::parse) else null
        }
    }.getOrNull()

    /** The ringtone's name, as Android says it (« Par défaut » for the phone's own). */
    fun ringtoneName(context: Context, uri: Uri?): String =
        if (uri == null) "Celle du téléphone"
        else runCatching { RingtoneManager.getRingtone(context, uri)?.getTitle(context) }.getOrNull() ?: "Sonnerie choisie"

    /** Sets its ringtone ([uri] null: back to the phone's own). */
    fun setRingtone(context: Context, id: Long, uri: Uri?): Boolean = runCatching {
        val values = ContentValues().apply { put(Contacts.CUSTOM_RINGTONE, uri?.toString()) }
        context.contentResolver.update(contactUri(id), values, null, null) > 0
    }.getOrDefault(false)

    /** Android's list to choose a ringtone, the contact's own already ticked. */
    fun ringtonePicker(current: Uri?, title: String): Intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, android.provider.Settings.System.DEFAULT_RINGTONE_URI)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current ?: android.provider.Settings.System.DEFAULT_RINGTONE_URI)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, title)

    /** What the list answered: null for « Par défaut » (the phone's own). */
    fun picked(result: Intent?): Pair<Boolean, Uri?> {
        if (result == null) return false to null
        @Suppress("DEPRECATION")
        val uri = result.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        return true to uri?.takeIf { it != android.provider.Settings.System.DEFAULT_RINGTONE_URI }
    }

    /**
     * Puts [image] (a photo chosen in the gallery) as the contact's photo:
     * made at most 720 px, on the raw contact that already has the photo,
     * else the phone's own one, else the Google one. Android makes the small one itself.
     */
    fun setPhoto(context: Context, id: Long, image: Uri): Boolean = runCatching {
        val bytes = jpeg(context, image, 720) ?: return false
        val r = context.contentResolver
        // The photo already there: replaced where it is.
        val existing = r.query(
            Data.CONTENT_URI, arrayOf(Data._ID), "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
            arrayOf(id.toString(), Photo.CONTENT_ITEM_TYPE), null,
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        if (existing != null) {
            val values = ContentValues().apply { put(Photo.PHOTO, bytes) }
            return r.update(ContentUris.withAppendedId(Data.CONTENT_URI, existing), values, null, null) > 0
        }
        val raw = rawContactFor(context, id) ?: return false
        val values = ContentValues().apply {
            put(Data.RAW_CONTACT_ID, raw)
            put(Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE)
            put(Data.IS_SUPER_PRIMARY, 1)
            put(Photo.PHOTO, bytes)
        }
        r.insert(Data.CONTENT_URI, values) != null
    }.getOrDefault(false)

    /** Messaging apps keep their own copy of a contact: a photo put there would be lost. */
    private val messengers = setOf("com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "com.viber.voip", "org.thoughtcrime.securesms", "com.facebook.messenger")

    private fun rawContactFor(context: Context, id: Long): Long? =
        context.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE), "${RawContacts.CONTACT_ID} = ?", arrayOf(id.toString()), null)
            ?.use { c ->
                val all = buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
                // The phone's own copy first (not sent to Google), the Google one only if there is no other.
                all.firstOrNull { it.second != "com.google" && it.second !in messengers }?.first ?: all.firstOrNull { it.second == "com.google" }?.first
            }

    private fun jpeg(context: Context, image: Uri, maxPx: Int): ByteArray? {
        val r = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        r.openInputStream(image)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
        val decoded = r.openInputStream(image)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        // Square, from the middle (a contact photo is shown round).
        val side = minOf(decoded.width, decoded.height)
        val square = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
        val sized = if (side > maxPx) Bitmap.createScaledBitmap(square, maxPx, maxPx, true) else square
        return ByteArrayOutputStream().use { out -> sized.compress(Bitmap.CompressFormat.JPEG, 90, out); out.toByteArray() }
    }

    /**
     * Blocking: the number copied, and Android's « blocked numbers » list
     * opened (only the phone's default call app may block). False if there is none.
     */
    fun block(context: Context, number: String): Boolean {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Numéro", number))
        val intent = context.getSystemService(TelecomManager::class.java)?.createManageBlockedNumbersIntent() ?: return false
        return app.wuos.apps.Installed.start(context, intent)
    }

    /** The photo shown for a contact (its small one), to be read again once changed. */
    fun photoUri(id: Long): String = Uri.withAppendedPath(contactUri(id), Contacts.Photo.CONTENT_DIRECTORY).toString()
}
