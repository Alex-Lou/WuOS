package app.wuos.tower

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wuos.control.Control
import app.wuos.control.ControlDevice
import app.wuos.control.Keys
import app.wuos.control.PaperKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * « Tour de contrôle › Urgence », the owner's side of the emergency control
 * (docs/controle-urgence.md): this phone's owner key, the paper code's public
 * key, the PC's, the file on the server and its devices. Each order is a new
 * file, signed here, checked here with the same rules as CI and the phones,
 * then sent to control.yml with the Tower's GitHub token. Nothing is sent until
 * the owner asks; until the first file is published, no phone changes anything.
 */
class UrgenceModel(context: Context, private val scope: CoroutineScope) {
    private val context = context.applicationContext
    private fun prefs() = context.getSharedPreferences("urgence", Context.MODE_PRIVATE)

    var phonePub by mutableStateOf(OwnerKey.publicB64())
        private set
    var paperPub by mutableStateOf(prefs().getString("paper_pub", null))
        private set
    var pcPub by mutableStateOf(prefs().getString("pc_pub", null))
        private set
    /** The file on the server now (null: not read yet). */
    var server by mutableStateOf<ControlDevice.Read?>(null)
        private set
    var error by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set

    val phoneId get() = phonePub?.let { Keys.ownerId("phone", it) }
    val paperId get() = paperPub?.let { Keys.ownerId("paper", it) }
    val pcId get() = pcPub?.let { Keys.ownerId("pc", it) }

    /** The published file, when there is one. */
    val doc get() = (server as? ControlDevice.Read.Found)?.doc

    fun refresh() = scope.launch { server = ControlDevice.fetch() }

    // ---------------------------------------------------------------- the keys

    fun createPhoneKey() = scope.launch {
        val ok = withContext(Dispatchers.Default) { OwnerKey.create() }
        phonePub = OwnerKey.publicB64()
        if (!ok || phonePub == null) error = "Android n'a pas pu créer la clé. Réessaie."
    }

    /** The paper code was written and retyped: only its public key is kept, never the code. */
    fun keepPaper(raw: ByteArray) {
        val pub = PaperKey.publicB64(raw)
        prefs().edit().putString("paper_pub", pub).apply()
        paperPub = pub
        notice = "Code de secours noté. Il n'est gardé nulle part sur ce téléphone."
    }

    /** Before the first file only: a new code may replace one not used yet. */
    fun forgetPaper() {
        prefs().edit().remove("paper_pub").apply()
        paperPub = null
    }

    /** The PC's public key (pasted or scanned from WuLink). False when it is not one. */
    fun keepPc(pasted: String): Boolean {
        val clean = pasted.trim().filter { !it.isWhitespace() }
        if (Keys.publicKey(clean) == null) return false
        prefs().edit().putString("pc_pub", clean).apply()
        pcPub = clean
        return true
    }

    // ---------------------------------------------------------------- the orders

    private fun now() = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()

    /** The current file, fresh from the server, to build the next one on; null (said why) when it can't be. */
    private suspend fun base(): Control.Doc? {
        val read = ControlDevice.fetch()
        server = read
        val doc = when (read) {
            is ControlDevice.Read.Found -> read.doc
            is ControlDevice.Read.None -> { error = "Aucun fichier publié : commence par « Publier le premier fichier »."; return null }
            is ControlDevice.Read.Failed -> { error = "Le serveur ne répond pas (${read.why}). Réessaie."; return null }
        }
        val sent = prefs().getLong("sent_seq", 0)
        val at = prefs().getLong("sent_at", 0)
        if (sent > doc.seq && System.currentTimeMillis() - at < 10 * 60_000L) {
            error = "L'ordre n° $sent est en cours de publication. Attends une minute, puis actualise."
            return null
        }
        if (phoneId == null || doc.owner(phoneId!!) == null) {
            error = "La clé de ce téléphone n'est pas parmi les propriétaires : signe depuis le PC."
            return null
        }
        return doc
    }

    /** Signs [json] with this phone's key. */
    private fun signPhone(json: JsonObject): JsonObject? {
        val id = phoneId ?: return null
        val sig = OwnerKey.sign(Control.signedBytes(json)) ?: return null
        return Control.addSig(json, id, sig)
    }

    private fun signPaper(json: JsonObject, raw: ByteArray): JsonObject {
        val pub = PaperKey.publicB64(raw)
        return Control.addSig(json, Keys.ownerId("paper", pub), Keys.sign(PaperKey.privateKey(raw), Control.signedBytes(json)))
    }

    /** Checked with the rules, then sent to control.yml. [done]: said once GitHub took it. */
    private suspend fun send(json: JsonObject, previous: Control.Doc?, done: String) {
        val doc = try { Control.shape(json).also { Control.accept(it, previous?.owners, previous?.seq) } } catch (e: Control.Refused) {
            error = "Pas envoyé : ${e.message}."
            return
        }
        val token = withContext(Dispatchers.IO) { TowerToken.load(context) }
        if (token == null) { error = "Colle d'abord le jeton GitHub de la Tour."; return }
        try {
            GitHub(token).dispatch("control.yml", mapOf("doc" to Keys.b64(doc.text.toByteArray(Charsets.UTF_8))))
            prefs().edit().putLong("sent_seq", doc.seq).putLong("sent_at", System.currentTimeMillis()).apply()
            error = null
            notice = done
        } catch (f: GitHub.Failure) {
            error = f.words
        }
    }

    private fun work(block: suspend () -> Unit) = scope.launch {
        if (busy) return@launch
        busy = true
        notice = null
        try { block() } finally { busy = false }
    }

    /** The very first file: this phone, the PC if known, the paper key; signed by the phone and the typed paper code. */
    fun bootstrap(typed: String) = work {
        val raw = PaperKey.read(typed)
        if (raw == null || PaperKey.publicB64(raw) != paperPub) { error = "Ce n'est pas le code de secours noté. Vérifie chaque groupe."; return@work }
        try {
            val owners = listOfNotNull(
                phonePub?.let { Control.Owner(Keys.ownerId("phone", it), "phone", it) },
                pcPub?.let { Control.Owner(Keys.ownerId("pc", it), "pc", it) },
                Control.Owner(Keys.ownerId("paper", paperPub!!), "paper", paperPub!!),
            )
            val signed = signPhone(Control.unsigned(1, now(), owners, emptyMap())) ?: run { error = "La clé de ce téléphone ne signe pas."; return@work }
            send(signPaper(signed, raw), null, "Premier fichier envoyé : il est publié dans une minute. Aucun appareil n'obéit tant qu'il n'a pas rejoint la Tour.")
        } finally {
            raw.fill(0)
        }
    }

    /** A device scanned (or pasted) from its « Rejoindre la Tour »: added, as always (« ok »). */
    fun addDevice(join: Control.Join, name: String) = work {
        val base = base() ?: return@work
        val entry = Control.deviceJson(Control.Device(join.device, name.trim().ifEmpty { join.name }.take(40), join.app, Control.State.OK,
            updates = true, installs = true, tower = join.app == "wuos"))
        val withFpr = join.wulinkFpr?.let { JsonObject(entry + ("wulink_fpr" to kotlinx.serialization.json.JsonPrimitive(it))) } ?: entry
        val json = signPhone(Control.next(base, now()) { it[join.device] = withFpr }) ?: run { error = "La clé de ce téléphone ne signe pas."; return@work }
        send(json, base, "« ${name.ifBlank { join.name }} » ajouté. Il obéira dès sa prochaine vérification.")
    }

    /** Restreindre, Quarantaine, Réactiver: one device's state. */
    fun setState(id: String, state: Control.State) = work {
        val base = base() ?: return@work
        val json = signPhone(Control.next(base, now()) { it[id] = Control.withState(it[id], state) }) ?: run { error = "La clé de ce téléphone ne signe pas."; return@work }
        val word = when (state) {
            Control.State.OK -> "réactivé"
            Control.State.RESTRICTED -> "restreint"
            Control.State.QUARANTINED -> "mis en quarantaine"
        }
        send(json, base, "Appareil $word. Il le verra à sa prochaine vérification (moins d'une heure, s'il est en ligne).")
    }

    /** « Oublier »: the device leaves the Tower (it stops obeying at its next look). */
    fun forget(id: String) = work {
        val base = base() ?: return@work
        val json = signPhone(Control.next(base, now()) { it.remove(id) }) ?: run { error = "La clé de ce téléphone ne signe pas."; return@work }
        send(json, base, "Appareil oublié : il quittera la Tour à sa prochaine vérification.")
    }

    // ---------------------------------------------------------------- the owners: 2 signatures

    /** An owner change waiting for its second signature: [json] signed by this phone, [base] the file it follows. */
    class Pending(val json: JsonObject, val base: Control.Doc, val what: String)

    var pending by mutableStateOf<Pending?>(null)
        private set

    /** The PC's key put among the owners (replacing an older PC key): needs a second signature. */
    fun preparePc() = work {
        val base = base() ?: return@work
        val pub = pcPub ?: run { error = "Ajoute d'abord la clé du PC."; return@work }
        val owners = base.owners.filter { it.role != "pc" } + Control.Owner(Keys.ownerId("pc", pub), "pc", pub)
        val json = signPhone(Control.next(base, now(), owners)) ?: run { error = "La clé de ce téléphone ne signe pas."; return@work }
        pending = Pending(json, base, "Ajouter le PC aux propriétaires")
    }

    fun cancelPending() { pending = null }

    /** What the PC signs (WuLink › Tour › « Signer »): the pending file, in base64. */
    fun pendingForPc(): String? = pending?.let { Keys.b64(it.json.toString().toByteArray(Charsets.UTF_8)) }

    /** The second signature from the typed paper code. */
    fun secondByPaper(typed: String) = work {
        val p = pending ?: return@work
        val raw = PaperKey.read(typed) ?: run { error = "Ce n'est pas un code de secours complet."; return@work }
        try {
            if (p.base.owner(Keys.ownerId("paper", PaperKey.publicB64(raw))) == null) { error = "Ce code de secours n'est pas celui des propriétaires."; return@work }
            send(signPaper(p.json, raw), p.base, "Propriétaires changés : publié dans une minute.")
            if (error == null) pending = null
        } finally {
            raw.fill(0)
        }
    }

    /** The second signature imported from the PC (its signature, base64 DER). */
    fun secondByPc(pasted: String) = work {
        val p = pending ?: return@work
        val sig = pasted.trim().filter { !it.isWhitespace() }
        val pc = p.base.owners.firstOrNull { it.role == "pc" && Keys.verify(it.pub, Control.signedBytes(p.json), sig) }
        if (pc == null) { error = "Cette signature n'est pas celle du PC propriétaire pour ce fichier."; return@work }
        send(Control.addSig(p.json, pc.id, sig), p.base, "Propriétaires changés : publié dans une minute.")
        if (error == null) pending = null
    }
}
