package app.wuos.mail

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wuos.R

/**
 * New mail while WuMail is closed: Android looks every 15 minutes (when there
 * is a network, as it sees fit to spare the battery), in each account kept,
 * and each new unread mail of an inbox gets its notification: who, the
 * subject, the start, and the account (when there are several). Touched:
 * opened in WuMail, in its account. « Lu »: marked read on the server.
 */
object MailWatch {
    private const val JOB = 7301
    /** The channel of the new mails' notifications (WuMail's icon gets its dot while one is there). */
    const val CHANNEL = "mail"
    private const val READ = "app.wuos.mail.READ"
    private const val EXTRA_ID = "id"
    const val EXTRA_OPEN = "wuos.mail.open"
    const val EXTRA_ACCOUNT = "wuos.mail.account"

    /** Asked once WuOS starts and after logging in; nothing when logged out. */
    fun schedule(context: Context) {
        val jobs = context.getSystemService(JobScheduler::class.java) ?: return
        if (MailAccount(context).emails.isEmpty()) { jobs.cancel(JOB); return }
        if (jobs.getPendingJob(JOB) != null) return
        // Refused by Android (a permission, a limit): no look-ups, never a crash.
        runCatching { jobs.schedule(
            JobInfo.Builder(JOB, ComponentName(context, MailJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60 * 1000L)
                .build(),
        ) }
    }

    /** [email] logged out: what was known of it is forgotten; no more looks once no account is left. */
    fun stop(context: Context, email: String) {
        prefs(context).edit().remove(known(email)).apply()
        if (MailAccount(context).emails.isEmpty()) context.getSystemService(JobScheduler::class.java)?.cancel(JOB)
    }

    // ------------------------------------------------------------ what is known

    /** Each account's own list (its first look only learns what is there). */
    private fun known(email: String) = "known:" + email.lowercase()
    private fun prefs(context: Context) = context.getSharedPreferences("mail_news", Context.MODE_PRIVATE)

    private fun known(context: Context, email: String): List<String>? =
        prefs(context).getString(known(email), null)?.split(',')?.filter { it.isNotEmpty() }

    private fun keep(context: Context, email: String, ids: List<String>) = prefs(context).edit().putString(known(email), ids.joinToString(",")).apply()

    /** Mails of [email] shown in WuMail's list: never announced afterwards; their notifications go. */
    fun saw(context: Context, email: String, ids: List<String>) {
        if (ids.isEmpty()) return
        synchronized(this) { keep(context, email, MailNews.learn(known(context, email), ids)) }
        ids.forEach { cancel(context, email, it) }
    }

    // ------------------------------------------------------------ the look

    /** One look at each account's inbox (off the main thread); one that fails does not stop the others. */
    fun check(context: Context) {
        val logins = MailAccount(context).all()
        logins.forEach { login -> runCatching { check(context, login, many = logins.size > 1) } }
    }

    internal fun check(context: Context, login: MailAccount.Login, many: Boolean) {
        val client = MailClient(login)
        val s = client.session()
        val inbox = Jmap.readMailboxes(client.call(Jmap.mailboxes(s.accountId)).getValue("mb")).firstOrNull { it.role == "inbox" } ?: return
        val unread = Jmap.readLines(client.call(*Jmap.list(s.accountId, inbox.id, null, limit = 30, unreadOnly = true)).getValue("l"))
        val result = synchronized(this) { MailNews.sort(unread, known(context, login.email)).also { keep(context, login.email, it.known) } }
        result.fresh.take(6).forEach { show(context, login.email, it, many) }
    }

    // ------------------------------------------------------------ notifications

    /** A mail's notification id: its account and its id (two accounts may share ids). */
    private fun id(email: String, mail: String) = 6000 + Math.floorMod((email.lowercase() + "/" + mail).hashCode(), 50_000)

    private fun show(context: Context, email: String, line: MailLine, many: Boolean) {
        val nid = id(email, line.id)
        if (app.wuos.panel.NotifMute.isOff(context, app.wuos.panel.NotifMute.MAIL)) return
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val m = context.getSystemService(NotificationManager::class.java) ?: return
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(NotificationChannel(CHANNEL, "Mails", NotificationManager.IMPORTANCE_DEFAULT))
        // WuMail's own window (its entry in the recent apps), which opens that mail.
        val open = PendingIntent.getActivity(context, nid, app.wuos.OwnAppActivity.intent(context, app.wuos.apps.OwnApp.MAIL)
            .putExtra(EXTRA_OPEN, line.id).putExtra(EXTRA_ACCOUNT, email), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val read = PendingIntent.getBroadcast(context, nid + 1, Intent(context, MailReadReceiver::class.java).setAction(READ)
            .putExtra(EXTRA_ID, line.id).putExtra(EXTRA_ACCOUNT, email), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val subject = line.subject.ifBlank { "(sans objet)" }
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(line.from?.shown ?: "Nouveau mail")
            .setContentText(subject)
            .setStyle(Notification.BigTextStyle().bigText(subject + "\n" + line.preview))
            .setCategory(Notification.CATEGORY_EMAIL)
            .apply { if (many) setSubText(email) }
            .setGroup(CHANNEL)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Lu", read).build())
            .build()
        runCatching { m.notify(nid, n) }
    }

    fun cancel(context: Context, email: String, mail: String) {
        context.getSystemService(NotificationManager::class.java)?.cancel(id(email, mail))
    }

    /** « Lu » touched: the mail and its account. */
    internal fun readFrom(intent: Intent): Pair<String, String>? {
        if (intent.action != READ) return null
        val id = intent.getStringExtra(EXTRA_ID) ?: return null
        val email = intent.getStringExtra(EXTRA_ACCOUNT) ?: return null
        return email to id
    }
}

/** What Android runs every 15 minutes: one look, on a thread of its own. */
class MailJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            runCatching { MailWatch.check(applicationContext) }
            // The passwords' rescue copy, to the mailbox if it changed (Mots de passe).
            runCatching { app.wuos.passwords.MailCopy.push(applicationContext) }
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}

/** « Lu » on a mail notification: marked read on the server. */
class MailReadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val (email, id) = MailWatch.readFrom(intent) ?: return
        MailWatch.cancel(context, email, id)
        val login = MailAccount(context).login(email) ?: return
        val pending = goAsync()
        Thread {
            try {
                val c = MailClient(login)
                c.call(Jmap.update(c.session().accountId, mapOf(id to Jmap.seen(true))))
            } catch (_: Exception) {
            } finally { pending.finish() }
        }.start()
    }
}

/** A mail to open, from its notification: WuMail takes it once shown (in its account). */
object MailOpen {
    data class Target(val email: String?, val id: String)

    var pending by mutableStateOf<Target?>(null)
    fun take(): Target? = pending.also { pending = null }

    /** The mail a notification's intent asks for, if any. */
    fun from(intent: Intent?) {
        val id = intent?.getStringExtra(MailWatch.EXTRA_OPEN) ?: return
        pending = Target(intent.getStringExtra(MailWatch.EXTRA_ACCOUNT), id)
    }
}
