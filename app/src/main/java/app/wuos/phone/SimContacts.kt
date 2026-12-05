package app.wuos.phone

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.SimPhonebookContract.ElementaryFiles
import android.provider.SimPhonebookContract.SimRecords

/**
 * A contact written on a SIM card: a short name and one number, all a card
 * keeps. Android 12 and later: its own SIM phonebook (SimPhonebookContract);
 * before: the older « icc/adn » one. Each maker does it its own way: false
 * when the card (or Android) refused.
 */
object SimContacts {
    /** What a card keeps: the name cut to [max] letters, the number with its digits and + only. */
    fun fit(name: String, number: String, max: Int = 14): Pair<String, String> =
        name.trim().take(maxOf(1, max)).trim() to number.filter { it.isDigit() || it == '+' }

    fun save(context: Context, subId: Int, name: String, number: String): Boolean = runCatching {
        val r = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val max = r.query(ElementaryFiles.getItemUri(subId, ElementaryFiles.EF_ADN), arrayOf(ElementaryFiles.NAME_MAX_LENGTH), null, null, null)
                ?.use { if (it.moveToFirst()) it.getInt(0) else null } ?: 14
            val (n, num) = fit(name, number, max)
            r.insert(SimRecords.getContentUri(subId, ElementaryFiles.EF_ADN), ContentValues().apply {
                put(SimRecords.NAME, n)
                put(SimRecords.PHONE_NUMBER, num)
            }) != null
        } else {
            val (n, num) = fit(name, number)
            r.insert(Uri.parse("content://icc/adn/subId/$subId"), ContentValues().apply {
                put("tag", n)
                put("number", num)
            }) != null
        }
    }.getOrDefault(false)
}
