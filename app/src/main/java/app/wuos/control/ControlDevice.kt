package app.wuos.control

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

/**
 * This phone's side of the emergency control (docs/controle-urgence.md), the
 * same in WuOS, WuPad and Wu Store. A closed door by default: until someone
 * chose « Rejoindre la Tour » here, nothing is read from the network and every
 * answer below is « allowed », as always.
 *
 * Once enrolled: the owners seen at that moment are pinned (trust on first
 * use, their fingerprint shown), and the control file is read again, at most
 * once an hour, by the update checks that already run. A new file is obeyed
 * only if it follows the rules ([Control.accept]) against the pinned owners
 * and the last number seen. What it can do: stop automatic updates and
 * installs, close the Store and the Tower. Never a wipe, and never the
 * keyboard or the home screen.
 */
object ControlDevice {
    private const val PREFS = "wu_control"
    private const val HOUR_MS = 60 * 60 * 1000L

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** This app's random id (made the first time « Rejoindre la Tour » opens), 16 hex. */
    fun id(context: Context): String {
        prefs(context).getString("id", null)?.let { return it }
        val made = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        prefs(context).edit().putString("id", made).commit()
        return made
    }

    /** wuos, wupad or wustore. */
    fun app(context: Context) = context.packageName.removePrefix("app.")

    /** The name given to the owner (he may change it in the Tower). */
    fun name(): String = listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }.distinct().joinToString(" ").take(40)

    /** The enrollment QR's text. */
    fun joinText(context: Context) = Control.joinJson(id(context), name(), app(context))

    fun enrolled(context: Context) = prefs(context).getBoolean("enrolled", false)

    /** This device's line in the last accepted file; null when not enrolled or not listed (then: as always). */
    fun device(context: Context): Control.Device? {
        val p = prefs(context)
        if (!p.getBoolean("enrolled", false)) return null
        val state = Control.State.of(p.getString("state", null)) ?: return null
        return Control.Device(id(context), p.getString("name", "").orEmpty(), app(context), state,
            p.getBoolean("updates", true), p.getBoolean("installs", true), p.getBoolean("tower", true))
    }

    fun state(context: Context): Control.State = device(context)?.state ?: Control.State.OK

    fun updatesAllowed(context: Context) = device(context)?.updatesAllowed ?: true
    fun installsAllowed(context: Context) = device(context)?.installsAllowed ?: true
    fun storeAllowed(context: Context) = device(context)?.storeAllowed ?: true
    fun towerAllowed(context: Context) = device(context)?.towerAllowed ?: true

    /** The calm banner of the Store and Réglages; null when all is as always. */
    fun banner(context: Context): String? {
        val d = device(context) ?: return null
        return when {
            d.state == Control.State.QUARANTINED -> "$BANNER. Le Store et la Tour sont fermés, les mises à jour en pause. Le clavier et l'accueil marchent comme d'habitude."
            d.state == Control.State.RESTRICTED || !d.updates || !d.installs -> "$BANNER. Les mises à jour et les installations sont en pause. Tout le reste marche comme d'habitude."
            else -> null
        }
    }

    const val BANNER = "Appareil restreint par la Tour"

    /** Shown when an install is refused. */
    const val NO_INSTALL = "Appareil restreint par la Tour : pas d'installation pour l'instant."

    // ---------------------------------------------------------------- reading the file

    sealed interface Read {
        data class Found(val doc: Control.Doc) : Read
        /** No file on the server (404): the Tower is not set up. */
        data object None : Read
        data class Failed(val why: String) : Read
    }

    /** The control file now on the server. Only called when enrolled, or from « Rejoindre la Tour ». */
    suspend fun fetch(url: String = Control.URL): Read = withContext(Dispatchers.IO) {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 5000; c.readTimeout = 5000
            c.setRequestProperty("Cache-Control", "no-cache")
            try {
                when (c.responseCode) {
                    404 -> Read.None
                    200 -> {
                        val bytes = c.inputStream.use { input -> input.readNBytesCapped(256 * 1024) } ?: return@withContext Read.Failed("fichier trop gros")
                        try { Read.Found(Control.read(String(bytes, Charsets.UTF_8))) } catch (e: Control.Refused) { Read.Failed(e.message ?: "illisible") }
                    }
                    else -> Read.Failed("le serveur répond ${c.responseCode}")
                }
            } finally { c.disconnect() }
        } catch (e: Exception) {
            Read.Failed("pas de connexion")
        }
    }

    private fun java.io.InputStream.readNBytesCapped(max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = read(buf); if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) return null
        }
        return out.toByteArray()
    }

    /**
     * The light look, from the update checks that already run: nothing unless
     * enrolled, and at most once an hour ([force]: now). Never throws.
     */
    suspend fun refresh(context: Context, force: Boolean = false) {
        if (!enrolled(context)) return
        val p = prefs(context)
        val now = System.currentTimeMillis()
        if (!force && now - p.getLong("checked", 0) in 0 until HOUR_MS) return
        p.edit().putLong("checked", now).apply()
        val doc = (fetch() as? Read.Found)?.doc ?: return
        runCatching { follow(context, doc) }
    }

    /** A file read from the server: obeyed if it follows the rules, else left aside (the last one stays). */
    @Synchronized
    fun follow(context: Context, doc: Control.Doc): Boolean {
        val owners = pinned(context) ?: return false
        val seq = prefs(context).getLong("seq", 0)
        if (doc.seq == seq) return false
        if (!Control.accepts(doc, owners, seq)) return false
        keep(context, doc)
        return true
    }

    // ---------------------------------------------------------------- joining

    /**
     * « Rejoindre la Tour », once the person saw the owners' fingerprint: the
     * owners of [doc] pinned, and this device starts obeying. [doc] must be signed
     * by at least one of its own owners (a stranger's file is never pinned).
     */
    @Synchronized
    fun join(context: Context, doc: Control.Doc): Boolean {
        if (Control.validSigners(doc, doc.owners).isEmpty()) return false
        prefs(context).edit().putBoolean("enrolled", true).putLong("checked", System.currentTimeMillis()).commit()
        keep(context, doc)
        return true
    }

    /** The pinned owners and last seq follow [doc]; this device's line kept (or, listed before and gone now: the signed order to leave). */
    private fun keep(context: Context, doc: Control.Doc) {
        val e = prefs(context).edit()
            .putString("owners", JsonArray(doc.owners.map(Control::ownerJson)).toString())
            .putLong("seq", doc.seq)
        val mine = doc.device(id(context))
        when {
            mine != null -> e.putBoolean("listed", true).putString("state", mine.state.key).putString("name", mine.name)
                .putBoolean("updates", mine.updates).putBoolean("installs", mine.installs).putBoolean("tower", mine.tower)
            prefs(context).getBoolean("listed", false) -> {
                // « Oublier » in the Tower: a signed file without this device. It leaves the Tower (its id stays).
                e.clear().putString("id", id(context))
            }
        }
        e.commit()
    }

    private fun pinned(context: Context): List<Control.Owner>? = runCatching {
        val text = prefs(context).getString("owners", null) ?: return null
        (kotlinx.serialization.json.Json.parseToJsonElement(text) as JsonArray).map { e ->
            val o = e as JsonObject
            fun s(k: String) = (o[k] as JsonPrimitive).content
            Control.Owner(s("id"), s("role"), s("pub"))
        }
    }.getOrNull()

    /** The pinned owners' fingerprint (to compare with the Tower's); null when not enrolled. */
    fun fingerprint(context: Context): String? = pinned(context)?.takeIf { enrolled(context) }?.let(Control::fingerprint)

    /** The last number obeyed. */
    fun seq(context: Context) = prefs(context).getLong("seq", 0)
}
