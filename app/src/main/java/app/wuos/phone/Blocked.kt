package app.wuos.phone

import android.content.ContentValues
import android.content.Context
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers

/**
 * The phone's blocked numbers, kept by Android (calls and SMS from them never
 * ring). Only the phone app (or SMS app) may read or change them: WuOS can,
 * once it is the phone app.
 */
object Blocked {
    fun allowed(context: Context): Boolean = runCatching { BlockedNumberContract.canCurrentUserBlockNumbers(context) }.getOrDefault(false) &&
        runCatching { context.contentResolver.query(BlockedNumbers.CONTENT_URI, arrayOf(BlockedNumbers.COLUMN_ID), null, null, null)?.close(); true }.getOrDefault(false)

    fun list(context: Context): List<Pair<Long, String>> = runCatching {
        context.contentResolver.query(BlockedNumbers.CONTENT_URI, arrayOf(BlockedNumbers.COLUMN_ID, BlockedNumbers.COLUMN_ORIGINAL_NUMBER), null, null, null)
            ?.use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1).orEmpty()) } }.orEmpty()
    }.getOrDefault(emptyList())

    fun block(context: Context, number: String): Boolean = runCatching {
        context.contentResolver.insert(BlockedNumbers.CONTENT_URI, ContentValues().apply { put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) }) != null
    }.getOrDefault(false)

    fun unblock(context: Context, number: String): Boolean = runCatching { BlockedNumberContract.unblock(context, number) > 0 }.getOrDefault(false)
}
