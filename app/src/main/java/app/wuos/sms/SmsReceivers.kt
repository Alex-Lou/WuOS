package app.wuos.sms

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Telephony
import app.wuos.phone.PhoneData

/** An SMS arrives (WuOS is the SMS app): kept in the phone's messages, and shown. */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull()?.filterNotNull().orEmpty()
        if (parts.isEmpty()) return
        val subId = intent.getIntExtra("subscription", -1)
        val pending = goAsync()
        Thread {
            try {
                // A long SMS comes in several parts: one message per sender.
                parts.groupBy { it.displayOriginatingAddress.orEmpty() }.forEach { (address, list) ->
                    val body = list.joinToString("") { it.displayMessageBody.orEmpty() }
                    val thread = Sms.keepReceived(context, address, body, list.first().timestampMillis, subId)
                    SmsNotifications.show(context, address, body, thread)
                    app.wuos.dash.Journal.info(context, "SMS", "Reçu de $address")
                }
            } finally { pending.finish() }
        }.start()
    }
}

/**
 * An MMS arrives (a photo, a group): WuOS does not download them yet. It says
 * so at once, so that nothing goes unseen (Réglages: back to the old SMS app).
 */
class MmsPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SmsNotifications.mmsWaiting(context)
        app.wuos.dash.Journal.warn(context, "MMS", "Reçu, pas encore lu par WuOS")
    }
}

/** « Reply with a message » when declining a call (WuOS is the SMS app): sent at once. */
class RespondViaMessageService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val number = intent?.data?.schemeSpecificPart?.substringBefore('?')
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
        if (!number.isNullOrBlank() && !text.isNullOrBlank()) {
            Thread { PhoneData.send(applicationContext, number, text, null); stopSelf(startId) }.start()
        } else stopSelf(startId)
        return START_NOT_STICKY
    }
}

/** « Send an SMS to… » from another app (WuOS is the SMS app): WuOS's conversation with that number. */
class ComposeActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val to = intent?.data?.schemeSpecificPart?.substringBefore('?')?.split(',', ';')?.firstOrNull { it.isNotBlank() }
        OpenThread.pending = to?.trim() ?: ""
        OpenThread.draft = intent?.getStringExtra("sms_body") ?: intent?.getStringExtra(Intent.EXTRA_TEXT)
        app.wuos.apps.Installed.start(applicationContext, OpenThread.wuos(this))
        finish()
    }
}

/** The conversation to open in WuOS (from a notification, or another app), taken once by its main screen. */
object OpenThread {
    /** Its number; "" for the list of conversations. */
    @Volatile var pending: String? = null
    @Volatile var draft: String? = null
    /** On WuOS's own intent (a notification): the number of the conversation to open. */
    const val EXTRA = "app.wuos.extra.OPEN_THREAD"
    fun take(): String? = pending.also { pending = null }

    fun wuos(context: Context): Intent =
        (if (app.wuos.system.Device.isHome(context)) Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(context.packageName)
        else Intent(context, app.wuos.MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
