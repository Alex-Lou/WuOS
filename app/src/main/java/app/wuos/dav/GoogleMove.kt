package app.wuos.dav

import android.accounts.Account
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import app.wuos.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * « Déplacer depuis Google »: copies the Google contacts on the phone into
 * the WuOS account (the next sync puts them on the server). Google keeps its
 * own, nothing is deleted; the same person twice becomes one card with every
 * number and mail. Runs on even if Réglages is left; a notification says when it is done.
 */
object GoogleMove {
    const val GOOGLE = "com.google"
    private const val CHANNEL = "wuos_contacts"

    sealed interface State {
        data object Idle : State
        data class Running(val done: Int, val total: Int) : State
        data class Done(val copied: Int, val merged: Int, val failed: Int) : State
        data class Failed(val message: String) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    /** How many Google contacts are on the phone. */
    fun count(context: Context): Int = runCatching { LocalContacts(context.contentResolver, null).rowsOfType(GOOGLE).size }.getOrDefault(0)

    /** When the copy was made (0: never), for the « couper Google » offer three weeks after. */
    fun movedAt(context: Context) = context.getSharedPreferences("dav", Context.MODE_PRIVATE).getLong("movedAt", 0)

    fun start(context: Context, account: Account) {
        if (_state.value is State.Running) return
        val app = context.applicationContext
        _state.value = State.Running(0, 0)
        scope.launch {
            _state.value = try { copy(app, account) } catch (e: Exception) {
                Log.w("WuContacts", "copie : ${e.message}"); State.Failed("La copie s'est arrêtée. Rien n'est perdu : tout reste chez Google.")
            }
            (_state.value as? State.Done)?.let { done ->
                app.getSharedPreferences("dav", Context.MODE_PRIVATE).edit().putLong("movedAt", System.currentTimeMillis()).apply()
                DavAccount.syncNow(app)
                tell(app, done)
            }
        }
    }

    fun reset() { if (_state.value !is State.Running) _state.value = State.Idle }

    private fun copy(context: Context, account: Account): State {
        val resolver = context.contentResolver
        val google = LocalContacts(resolver, null).rowsOfType(GOOGLE).map { it.card.copy(uid = "", extra = emptyList()) }
        // The same person twice at Google: one card.
        val unique = mutableListOf<Card>()
        var merged = 0
        google.forEach { g ->
            val i = unique.indexOfFirst { Match.same(it, g) }
            if (i >= 0) { unique[i] = Match.merged(unique[i], g); merged++ } else unique += g
        }
        val ours = LocalContacts(resolver, account)
        val have = ours.rows().filter { !it.deleted }
        var copied = 0; var failed = 0
        unique.forEachIndexed { n, g ->
            try {
                val twin = have.firstOrNull { Match.same(it.card, g) }
                if (twin != null) { ours.addMissing(twin.id, twin.card, g); merged++ } else { ours.insertNew(g); copied++ }
            } catch (e: Exception) { failed++; Log.w("WuContacts", "copie d'une fiche : ${e.message}") }
            _state.value = State.Running(n + 1, unique.size)
        }
        return State.Done(copied, merged, failed)
    }

    private fun tell(context: Context, done: State.Done) = runCatching {
        val m = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(NotificationChannel(CHANNEL, "Contacts et agenda", NotificationManager.IMPORTANCE_DEFAULT))
        val text = "${done.copied} contacts copiés" + (if (done.merged > 0) ", ${done.merged} doublons fusionnés" else "") +
            (if (done.failed > 0) ", ${done.failed} restés chez Google" else "")
        m.notify(4201, NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_launcher_monochrome).setContentTitle("Copie terminée")
            .setContentText(text).setAutoCancel(true).build())
    }
}
