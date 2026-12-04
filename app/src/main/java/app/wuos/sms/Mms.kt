package app.wuos.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.FileProvider
import app.wuos.dash.Journal
import java.io.ByteArrayOutputStream
import java.io.File
import android.provider.Telephony.Mms as M

/**
 * MMS (photos, groups) once WuOS is the SMS app. Android's own MMS service
 * does the network part (download, upload) on the mobile data; WuOS reads and
 * writes the MMS's binary form (Pdu) and keeps the MMS in the phone's
 * messages, where the conversations already show them.
 *
 *  1. A notice arrives (MmsPushReceiver) → [download] → [MmsDownloadedReceiver]:
 *     kept in the inbox, notified, « received » said to the operator.
 *  2. A photo sent → [send] (kept in the outbox) → [MmsSentReceiver]: sent or failed.
 */
object Mms {
    private const val AUTHORITY = "app.wuos.mms"
    private const val EXTRA_FILE = "file"
    private const val EXTRA_SUB = "sub"
    private const val EXTRA_TX = "tx"
    private const val EXTRA_LOCATION = "location"
    private const val EXTRA_MESSAGE = "message"

    // Message boxes and address types of the phone's MMS table.
    private const val BOX_INBOX = 1
    private const val BOX_SENT = 2
    private const val BOX_OUTBOX = 4
    private const val BOX_FAILED = 5
    private const val ADDR_FROM = 137
    private const val ADDR_TO = 151
    private const val ADDR_CC = 130

    private fun manager(context: Context, subId: Int): SmsManager {
        val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
        return if (subId < 0) base
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) base.createForSubscriptionId(subId)
        else @Suppress("DEPRECATION") SmsManager.getSmsManagerForSubscriptionId(subId)
    }

    /** A file of ours, readable and writable by Android's MMS service through a content:// link. */
    private fun file(context: Context, name: String): Pair<File, Uri> {
        val dir = File(context.cacheDir, "mms").apply { mkdirs() }
        val f = File(dir, name)
        return f to FileProvider.getUriForFile(context, AUTHORITY, f)
    }

    // ------------------------------------------------------------ receiving

    /** Asks Android to download the MMS the [notice] announces (on the mobile data). */
    fun download(context: Context, notice: Pdu.Notice, subId: Int) {
        val name = "in-" + notice.transactionId.filter { it.isLetterOrDigit() }.take(40) + "-" + System.currentTimeMillis() + ".pdu"
        val (f, uri) = file(context, name)
        val done = Intent(context, MmsDownloadedReceiver::class.java)
            .putExtra(EXTRA_FILE, f.absolutePath).putExtra(EXTRA_SUB, subId)
            .putExtra(EXTRA_TX, notice.transactionId).putExtra(EXTRA_LOCATION, notice.location)
        val pending = PendingIntent.getBroadcast(context, name.hashCode(), done, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching { manager(context, subId).downloadMultimediaMessage(context, notice.location, uri, null, pending) }
            .onFailure {
                Journal.warn(context, "MMS", "Téléchargement impossible : ${it.javaClass.simpleName}")
                SmsNotifications.mmsFailed(context, notice, subId)
            }
    }

    /** The MMS downloaded in [f]: kept in the inbox; its conversation, its sender and a short text. */
    internal fun keepDownloaded(context: Context, f: File): Triple<Long, String, String>? {
        val r = Pdu.retrieved(f.readBytes()) ?: return null
        val from = r.from ?: "?"
        val mine = ownNumbers(context)
        val others = (listOf(from) + r.to + r.cc).filter { it.isNotBlank() && !isMine(it, mine) }.distinct()
        val thread = Telephony.Threads.getOrCreateThreadId(context, others.ifEmpty { listOf(from) }.toSet())
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(M.THREAD_ID, thread); put(M.MESSAGE_BOX, BOX_INBOX)
            put(M.DATE, now / 1000); put(M.DATE_SENT, r.date ?: (now / 1000))
            put(M.READ, 0); put(M.SEEN, 0)
            put(M.MESSAGE_TYPE, Pdu.RETRIEVE_CONF); put(M.MMS_VERSION, 0x12)
            put(M.CONTENT_TYPE, r.contentType)
            r.messageId?.let { put(M.MESSAGE_ID, it) }
            r.subject?.let { put(M.SUBJECT, it); put(M.SUBJECT_CHARSET, 106) }
        }
        val msg = context.contentResolver.insert(M.Inbox.CONTENT_URI, values) ?: return null
        val id = msg.lastPathSegment ?: return null
        addAddress(context, id, from, ADDR_FROM)
        r.to.forEach { addAddress(context, id, it, ADDR_TO) }
        r.cc.forEach { addAddress(context, id, it, ADDR_CC) }
        r.parts.forEachIndexed { i, p -> addPart(context, id, p, i) }
        val text = r.parts.filter { it.isText && it.type == "text/plain" }.joinToString("\n") { it.text() }.trim()
        val photos = r.parts.count { it.type.startsWith("image/") }
        val summary = text.ifEmpty { if (photos > 1) "📷 $photos photos" else if (photos == 1) "📷 Photo" else "MMS" }
        return Triple(thread, from, summary)
    }

    private fun addAddress(context: Context, id: String, address: String, type: Int) {
        val v = ContentValues().apply { put(M.Addr.ADDRESS, address); put(M.Addr.TYPE, type); put(M.Addr.CHARSET, 106) }
        runCatching { context.contentResolver.insert(Uri.parse("content://mms/$id/addr"), v) }
    }

    private fun addPart(context: Context, id: String, p: Pdu.Part, i: Int) {
        val name = p.name ?: "part$i"
        val v = ContentValues().apply {
            put(M.Part.MSG_ID, id); put(M.Part.SEQ, i)
            put(M.Part.CONTENT_TYPE, p.type)
            put(M.Part.CONTENT_LOCATION, name); put(M.Part.NAME, name)
            put(M.Part.CONTENT_ID, "<$name>")
            if (p.isText) { put(M.Part.CHARSET, 106); put(M.Part.TEXT, p.text()) }
        }
        val part = runCatching { context.contentResolver.insert(Uri.parse("content://mms/$id/part"), v) }.getOrNull() ?: return
        // A photo, a sound…: its bytes go into the part's own file.
        if (!p.isText) runCatching { context.contentResolver.openOutputStream(part)?.use { it.write(p.data) } }
    }

    /** « Received », to the operator (else it may send the notice again). Best effort. */
    internal fun acknowledge(context: Context, transactionId: String, subId: Int) {
        runCatching {
            val (f, uri) = file(context, "ack-" + System.currentTimeMillis() + ".pdu")
            f.writeBytes(Pdu.notifyResp(transactionId))
            manager(context, subId).sendMultimediaMessage(context, uri, null, null, null)
        }
    }

    /** The phone's own numbers (its SIMs), not to be a member of its own conversations. */
    private fun ownNumbers(context: Context): List<String> = runCatching {
        val sm = context.getSystemService(SubscriptionManager::class.java)
        @Suppress("DEPRECATION", "MissingPermission")
        sm.activeSubscriptionInfoList.orEmpty().mapNotNull { it.number?.takeIf { n -> n.isNotBlank() } }
    }.getOrDefault(emptyList())

    /** The same number, written « 06… » or « +336… »: compared on its last 9 figures. */
    fun isMine(address: String, mine: List<String>): Boolean {
        val a = address.filter { it.isDigit() }.takeLast(9)
        return a.length >= 6 && mine.any { it.filter { c -> c.isDigit() }.takeLast(9) == a }
    }

    // ------------------------------------------------------------ sending

    /** The largest MMS the operator takes (its setting; 300 KB otherwise). */
    private fun maxSize(context: Context, subId: Int): Int = runCatching {
        manager(context, subId).carrierConfigValues.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, 300 * 1024)
    }.getOrDefault(300 * 1024).coerceIn(100 * 1024, 1024 * 1024)

    /**
     * Sends [photo] (and [text]) to [to]: the photo made small enough for the
     * operator, the MMS kept in the outbox until Android says sent or failed.
     */
    fun send(context: Context, to: List<String>, photo: Uri?, text: String, subId: Int): Boolean = runCatching {
        val limit = maxSize(context, subId)
        val parts = ArrayList<Pdu.Part>()
        photo?.let { parts += Pdu.Part("image/jpeg", "photo.jpg", null, jpeg(context, it, (limit * 0.85).toInt()) ?: return false) }
        if (text.isNotBlank()) parts += Pdu.Part("text/plain", "text.txt", 106, text.trim().toByteArray())
        if (parts.isEmpty() || to.isEmpty()) return false
        val tx = "W" + System.currentTimeMillis().toString(36)
        val pdu = Pdu.sendReq(tx, to, parts)
        val kept = keepSending(context, to, parts, subId)
        val (f, uri) = file(context, "out-$tx.pdu")
        f.writeBytes(pdu)
        val done = Intent(context, MmsSentReceiver::class.java).putExtra(EXTRA_FILE, f.absolutePath)
            .apply { kept?.let { putExtra(EXTRA_MESSAGE, it.toString()) } }
        val pending = PendingIntent.getBroadcast(context, tx.hashCode(), done, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager(context, subId).sendMultimediaMessage(context, uri, null, null, pending)
        true
    }.onFailure { Journal.warn(context, "MMS", "Envoi impossible : ${it.javaClass.simpleName}") }.getOrDefault(false)

    private fun keepSending(context: Context, to: List<String>, parts: List<Pdu.Part>, subId: Int): Uri? = runCatching {
        val thread = Telephony.Threads.getOrCreateThreadId(context, to.toSet())
        val values = ContentValues().apply {
            put(M.THREAD_ID, thread); put(M.MESSAGE_BOX, BOX_OUTBOX)
            put(M.DATE, System.currentTimeMillis() / 1000); put(M.READ, 1); put(M.SEEN, 1)
            put(M.MESSAGE_TYPE, Pdu.SEND_REQ); put(M.MMS_VERSION, 0x12)
            put(M.CONTENT_TYPE, "application/vnd.wap.multipart.mixed")
            if (subId >= 0) put(M.SUBSCRIPTION_ID, subId)
        }
        val msg = context.contentResolver.insert(M.Outbox.CONTENT_URI, values) ?: return null
        val id = msg.lastPathSegment ?: return null
        addAddress(context, id, "insert-address-token", ADDR_FROM)
        to.forEach { addAddress(context, id, it, ADDR_TO) }
        parts.forEachIndexed { i, p -> addPart(context, id, p, i) }
        msg
    }.getOrNull()

    internal fun sentResult(context: Context, message: Uri?, ok: Boolean) {
        if (ok) Journal.info(context, "MMS", "Envoyé") else Journal.warn(context, "MMS", "Envoi échoué")
        message ?: return
        runCatching { context.contentResolver.update(message, ContentValues().apply { put(M.MESSAGE_BOX, if (ok) BOX_SENT else BOX_FAILED) }, null, null) }
    }

    /** The photo as a JPEG of at most [max] bytes: smaller and smaller until it fits. */
    private fun jpeg(context: Context, uri: Uri, max: Int): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var side = 1600
        while (side >= 320) {
            val sample = Integer.highestOneBit(maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / side))
            val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
            val scale = side.toFloat() / maxOf(bmp.width, bmp.height)
            val sized = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
            for (quality in intArrayOf(85, 70, 55)) {
                val out = ByteArrayOutputStream()
                sized.compress(Bitmap.CompressFormat.JPEG, quality, out)
                if (out.size() <= max) return out.toByteArray()
            }
            side = side * 3 / 4
        }
        return null
    }

    // ------------------------------------------------------------ extras of the receivers

    internal fun fileOf(intent: Intent) = intent.getStringExtra(EXTRA_FILE)?.let(::File)
    internal fun subOf(intent: Intent) = intent.getIntExtra(EXTRA_SUB, -1)
    internal fun txOf(intent: Intent) = intent.getStringExtra(EXTRA_TX)
    internal fun noticeOf(intent: Intent): Pdu.Notice? {
        val tx = intent.getStringExtra(EXTRA_TX) ?: return null
        val location = intent.getStringExtra(EXTRA_LOCATION) ?: return null
        return Pdu.Notice(tx, location, null, null)
    }
    internal fun messageOf(intent: Intent) = intent.getStringExtra(EXTRA_MESSAGE)?.let(Uri::parse)
    internal fun retryIntent(context: Context, notice: Pdu.Notice, subId: Int): Intent =
        Intent(context, MmsRetryReceiver::class.java).putExtra(EXTRA_TX, notice.transactionId).putExtra(EXTRA_LOCATION, notice.location).putExtra(EXTRA_SUB, subId)
}

/** Android's answer after a download: the MMS kept and shown, or a « Réessayer ». */
class MmsDownloadedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val f = Mms.fileOf(intent) ?: return
        val subId = Mms.subOf(intent)
        val ok = resultCode == Activity.RESULT_OK && f.length() > 0
        val pending = goAsync()
        Thread {
            try {
                val kept = if (ok) runCatching { Mms.keepDownloaded(context, f) }.getOrNull() else null
                if (kept != null) {
                    val (thread, from, summary) = kept
                    SmsNotifications.show(context, from, summary, thread)
                    Journal.info(context, "MMS", "Reçu de $from")
                    Mms.txOf(intent)?.let { Mms.acknowledge(context, it, subId) }
                } else {
                    Journal.warn(context, "MMS", "Téléchargement échoué (code $resultCode)")
                    Mms.noticeOf(intent)?.let { SmsNotifications.mmsFailed(context, it, subId) }
                }
            } finally {
                f.delete()
                pending.finish()
            }
        }.start()
    }
}

/** « Réessayer » on the notification of an MMS not downloaded. */
class MmsRetryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SmsNotifications.cancelMmsFailed(context)
        Mms.noticeOf(intent)?.let { Mms.download(context, it, Mms.subOf(intent)) }
    }
}

/** Android's answer after sending an MMS. */
class MmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ok = resultCode == Activity.RESULT_OK
        val message = Mms.messageOf(intent)
        val pending = goAsync()
        Thread {
            try { Mms.sentResult(context, message, ok) } finally {
                Mms.fileOf(intent)?.delete()
                pending.finish()
            }
        }.start()
    }
}
