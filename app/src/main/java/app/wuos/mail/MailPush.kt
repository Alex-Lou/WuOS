package app.wuos.mail

import android.content.Context
import okhttp3.Call
import java.util.concurrent.ConcurrentHashMap

/**
 * New mail at once while WuOS is on screen: one look when it comes back, then
 * the server tells of each change (JMAP push) and the inbox gets a look (its
 * notification, WuMail's dot). WuOS off screen: the links close, and Android's
 * 15-minute look ([MailWatch]) is all there is, to spare the battery.
 */
object MailPush {
    @Volatile private var on = false
    @Volatile private var round = 0
    private val calls = ConcurrentHashMap<String, Call>()

    /** The home and WuOS's own apps each in their window: the links stay while any of them is on screen. */
    private val shown = app.wuos.system.OnScreen()

    /** WuOS on screen ([who]: the home, or one of its own apps in its window): a link per account kept. */
    fun start(context: Context, who: String) {
        shown.take(who)
        open(context)
    }

    /** [who] off screen: the links close, unless another of WuOS's windows came on screen meanwhile. */
    fun stop(who: String) {
        if (shown.leave(who)) close()
    }

    private fun open(context: Context) {
        val app = context.applicationContext
        val r = synchronized(this) { if (on) return; on = true; ++round }
        Thread {
            val logins = runCatching { MailAccount(app).all() }.getOrDefault(emptyList())
            logins.forEach { login ->
                // Never a crash of WuOS for the mail: whatever goes wrong stays in this thread.
                Thread({ runCatching { follow(app, login, logins.size > 1, r) } }, "mail-push").apply { isDaemon = true }.start()
            }
        }.start()
    }

    private fun close() {
        synchronized(this) { on = false; round++ }
        calls.values.forEach { it.cancel() }
        calls.clear()
    }

    /** An account logged in or out: the links start again (when on screen). */
    fun accountsChanged(context: Context) {
        if (!on) return
        close()
        open(context)
    }

    private fun live(r: Int) = on && r == round

    /** One account: a look, then listen; on a broken link, again a little later (5 s, then up to 2 min). */
    private fun follow(context: Context, login: MailAccount.Login, many: Boolean, r: Int) {
        var wait = 5_000L
        while (live(r) && MailAccount(context).login(login.email) != null) {
            try {
                MailWatch.check(context, login, many) // what came while the link was closed
                MailClient(login).listen(onOpen = { calls[login.email] = it }, stop = { !live(r) }) {
                    runCatching { MailWatch.check(context, login, many) }
                }
                wait = 5_000L
            } catch (e: MailError) {
                if (e.type == "unauthorized") return // a password changed elsewhere: WuMail says so when opened
            } catch (_: Exception) {
            }
            if (!live(r)) return
            Thread.sleep(wait)
            wait = minOf(wait * 2, 120_000L)
        }
    }
}
