package app.wuos.keyboard

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat

/**
 * The keyboard goes the moment what it typed in is left, never after. By itself it waits: for the field to be gone
 * (WuOS's drawers keep theirs until their closing effect has played, a second or more), or for the next window to be
 * ready (the home coming back from another app). Here it is told at once.
 */
object KeyboardAway {
    private const val ACTION = "app.wuos.keyboard.AWAY"
    private const val ASKED_AT = "at"

    /** From a field of this window. */
    fun from(activity: Activity) {
        val token = activity.window?.decorView?.windowToken ?: return
        runCatching { activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(token, 0) }
    }

    /**
     * From a field of another app, as the home comes back: only the keyboard itself can go then. Told to WuOS's own
     * (another keyboard never hears it), which runs in a process of its own.
     */
    fun everywhere(context: Context) {
        runCatching {
            context.sendBroadcast(
                Intent(ACTION).setPackage(context.packageName).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(ASKED_AT, SystemClock.uptimeMillis()),
            )
        }
    }

    /** In the keyboard: [go] when told to. Returns what stops listening. */
    internal fun listen(context: Context, go: (askedAt: Long) -> Unit): () -> Unit {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = go(intent.getLongExtra(ASKED_AT, 0L))
        }
        // Only WuOS can say it.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        return { runCatching { context.unregisterReceiver(receiver) } }
    }

    /** Opened since it was asked to go (the home's search touched at once): it stays. */
    internal fun goes(openedAt: Long, askedAt: Long) = openedAt < askedAt
}
