package app.wuos.phone

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager

/**
 * The phone's blocked numbers, kept by Android (calls and SMS from them never
 * ring). Only the phone app (or SMS app) may read or change them: WuOS can,
 * once it is the phone app; otherwise Android's own list is opened. Everything
 * here reads or writes Android's list: off the main thread. Never throws.
 */
object Blocked {
    /** A line of Android's list: as typed, and as Android wrote it the international way (may be blank). */
    data class Row(val id: Long, val number: String, val e164: String)

    fun allowed(context: Context): Boolean = runCatching { BlockedNumberContract.canCurrentUserBlockNumbers(context) }.getOrDefault(false) &&
        runCatching { context.contentResolver.query(BlockedNumbers.CONTENT_URI, arrayOf(BlockedNumbers.COLUMN_ID), null, null, null)?.close(); true }.getOrDefault(false)

    fun list(context: Context): List<Pair<Long, String>> = rows(context).map { it.id to it.number }

    fun rows(context: Context): List<Row> = runCatching {
        context.contentResolver.query(
            BlockedNumbers.CONTENT_URI,
            arrayOf(BlockedNumbers.COLUMN_ID, BlockedNumbers.COLUMN_ORIGINAL_NUMBER, BlockedNumbers.COLUMN_E164_NUMBER), null, null, null,
        )?.use { c -> buildList { while (c.moveToNext()) add(Row(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty())) } }.orEmpty()
    }.getOrDefault(emptyList())

    /** Is [number] blocked? Null: not known (WuOS is not the phone app, or Android did not say). */
    fun isBlocked(context: Context, number: String): Boolean? {
        if (number.isBlank() || !allowed(context)) return null
        val system = runCatching { BlockedNumberContract.isBlocked(context, number) }.getOrNull()
        if (system == true) return true
        val ours = runCatching { matching(context, number).isNotEmpty() }.getOrNull()
        return if (ours == true) true else system ?: ours
    }

    /** What a sheet shows for [number]. */
    fun state(context: Context, number: String): BlockState = BlockSheet.state(isBlocked(context, number))

    fun block(context: Context, number: String): Boolean = runCatching {
        if (number.isBlank()) return false
        if (isBlocked(context, number) == true) return true
        context.contentResolver.insert(BlockedNumbers.CONTENT_URI, ContentValues().apply { put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) }) != null
    }.getOrDefault(false)

    /**
     * Unblocks [number] however it was written in the list (« +33 6… » for
     * « 06… »): each matching line removed by its id; Android's own unblock
     * (exact writing) only if none matched. True if something was removed.
     */
    fun unblock(context: Context, number: String): Boolean {
        if (number.isBlank()) return false
        var removed = matching(context, number).sumOf { id -> removeRow(context, id) }
        if (removed == 0) removed = runCatching { BlockedNumberContract.unblock(context, number) }.getOrDefault(0)
        return removed > 0
    }

    /** Removes one line of the list (« Débloquer » in « Numéros bloqués »). */
    fun unblockId(context: Context, id: Long): Boolean = removeRow(context, id) > 0

    private fun removeRow(context: Context, id: Long): Int =
        runCatching { context.contentResolver.delete(ContentUris.withAppendedId(BlockedNumbers.CONTENT_URI, id), null, null) }.getOrDefault(0)

    /** The ids of the lines of the list that are [number]. */
    private fun matching(context: Context, number: String): List<Long> {
        val iso = country(context)
        val code = BlockMatch.callingCode(iso)
        val mine = e164(number, iso)
        return rows(context).filter { row ->
            val theirs = row.e164.ifBlank { null } ?: e164(row.number, iso)
            when {
                // Both written the international way by Android: that decides.
                mine != null && theirs != null -> mine == theirs
                else -> BlockMatch.same(number, row.number, code) || (row.e164.isNotBlank() && BlockMatch.same(number, row.e164, code)) ||
                    runCatching { PhoneNumberUtils.compare(context, number, row.number) }.getOrDefault(false)
            }
        }.map { it.id }
    }

    private fun e164(number: String, iso: String?): String? =
        if (iso.isNullOrBlank()) null else runCatching { PhoneNumberUtils.formatNumberToE164(number, iso.uppercase()) }.getOrNull()?.ifBlank { null }

    /** The SIM's country (« fr »), else the network's. No permission needed. */
    private fun country(context: Context): String? = runCatching {
        val tm = context.getSystemService(TelephonyManager::class.java)
        tm?.simCountryIso?.ifBlank { null } ?: tm?.networkCountryIso?.ifBlank { null }
    }.getOrNull()

    /**
     * Android's own « Numéros bloqués » screen (any app may open it; the phone's
     * phone app shows it). False if this phone has none: [number] is then copied.
     */
    fun openAndroidList(context: Context, number: String? = null): Boolean {
        val intent = runCatching { context.getSystemService(TelecomManager::class.java)?.createManageBlockedNumbersIntent() }.getOrNull()
        if (intent != null && app.wuos.apps.Installed.start(context, intent)) return true
        if (!number.isNullOrBlank()) runCatching {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Numéro", number))
        }
        return false
    }
}
