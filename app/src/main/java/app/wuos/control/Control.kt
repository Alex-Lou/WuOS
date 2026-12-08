package app.wuos.control

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The emergency control file (docs/controle-urgence.md, format v1): what it
 * holds, whether a new one may follow the last one, what it says of one device,
 * and how the owner's Tower makes the next one. The same rules as CI's
 * (.github/scripts/control_validate.py) and the PC's. Pure Kotlin, tested.
 *
 * Nothing here does anything by itself: a phone only obeys once it was
 * enrolled ([ControlDevice]), and the file exists only once the owner made it.
 */
object Control {
    const val URL = "https://apps.memocat.fr/control/control.json"

    val ROLES = listOf("phone", "pc", "paper")

    /** What the file says of a device. */
    enum class State(val key: String) {
        /** As always. */
        OK("ok"),
        /** No automatic update, no install. */
        RESTRICTED("restricted"),
        /** Plus no Store, no Tower, no WuLink. Never a wipe; the keyboard and the home always work. */
        QUARANTINED("quarantined"),
        ;

        companion object {
            fun of(key: String?) = entries.firstOrNull { it.key == key }
        }
    }

    data class Owner(val id: String, val role: String, val pub: String)

    data class Device(
        val id: String,
        val name: String,
        val app: String,
        val state: State,
        val updates: Boolean,
        val installs: Boolean,
        val tower: Boolean,
    ) {
        /** May it update by itself (the night's updates, WuPad's)? */
        val updatesAllowed get() = state == State.OK && updates
        /** May it install anything (the Store, an update by hand)? */
        val installsAllowed get() = state == State.OK && installs
        val storeAllowed get() = state != State.QUARANTINED
        val towerAllowed get() = state != State.QUARANTINED && tower
    }

    /** A document read and checked for its shape: [json] is the whole of it (signatures included). */
    class Doc(val json: JsonObject, val seq: Long, val owners: List<Owner>, val devices: Map<String, Device>, val sigs: List<Pair<String, String>>) {
        val issued get() = (json["issued"] as? JsonPrimitive)?.content.orEmpty()
        fun device(id: String) = devices[id]
        fun owner(id: String) = owners.firstOrNull { it.id == id }
        /** The text sent to CI and kept on the server. */
        val text get() = json.toString()
    }

    class Refused(message: String) : Exception(message)

    // ---------------------------------------------------------------- reading

    /** [text] as a v1 document; [Refused] (in French) when it is not one. */
    fun read(text: String): Doc = try { shape(Canonical.parse(text)) } catch (e: Canonical.Refused) { throw Refused(e.message ?: "illisible") }

    fun shape(o: JsonObject): Doc {
        if (o.int("v") != 1L) throw Refused("version inconnue")
        val seq = o.int("seq")?.takeIf { it >= 1 } ?: throw Refused("numéro (seq) manquant")
        if ((o["issued"] as? JsonPrimitive)?.isString != true) throw Refused("date (issued) manquante")
        val owners = (o["owners"] as? JsonArray)?.map { e ->
            val x = e as? JsonObject ?: throw Refused("propriétaire illisible")
            val id = x.str("id")?.takeIf { it.isNotEmpty() } ?: throw Refused("propriétaire sans id")
            val role = x.str("role")?.takeIf { it in ROLES } ?: throw Refused("propriétaire $id : rôle inconnu")
            val pub = x.str("pub")?.takeIf { Keys.publicKey(it) != null } ?: throw Refused("propriétaire $id : clé illisible")
            Owner(id, role, pub)
        }?.takeIf { it.isNotEmpty() } ?: throw Refused("aucun propriétaire")
        if (owners.map { it.id }.toSet().size != owners.size || owners.map { it.pub }.toSet().size != owners.size) throw Refused("propriétaire en double")
        val devices = (o["devices"] as? JsonObject ?: throw Refused("liste des appareils manquante")).mapValues { (id, e) ->
            val d = e as? JsonObject ?: throw Refused("appareil $id illisible")
            val state = State.of(d.str("state")) ?: throw Refused("appareil $id : état inconnu")
            fun flag(key: String): Boolean {
                val v = d[key] ?: return true
                return (v as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: throw Refused("appareil $id : $key n'est ni vrai ni faux")
            }
            for (key in listOf("name", "app", "wulink_fpr")) d[key]?.let { if ((it as? JsonPrimitive)?.isString != true) throw Refused("appareil $id : $key n'est pas un texte") }
            Device(id, d.str("name").orEmpty(), d.str("app").orEmpty(), state, flag("updates"), flag("installs"), flag("tower"))
        }
        val sigs = (o["sig"] as? JsonArray ?: throw Refused("signatures manquantes")).map { e ->
            val s = e as? JsonObject ?: throw Refused("signature illisible")
            (s.str("by") ?: throw Refused("signature sans auteur")) to (s.str("sig") ?: throw Refused("signature vide"))
        }
        return Doc(o, seq, owners, devices, sigs)
    }

    // ---------------------------------------------------------------- the rules

    /** What the signatures cover: the canonical form without « sig ». */
    fun signedBytes(json: JsonObject): ByteArray = Canonical.bytes(JsonObject(json - "sig"))

    /** The ids of [owners] whose signature of [doc] is valid (each counted once). */
    fun validSigners(doc: Doc, owners: List<Owner>): Set<String> {
        val data = signedBytes(doc.json)
        return doc.sigs.mapNotNull { (by, sig) ->
            val owner = owners.firstOrNull { it.id == by } ?: return@mapNotNull null
            by.takeIf { Keys.verify(owner.pub, data, sig) }
        }.toSet()
    }

    /** The owners as a set (their order is no change). */
    fun ownerSet(owners: List<Owner>): Set<Triple<String, String, String>> = owners.map { Triple(it.id, it.role, it.pub) }.toSet()

    /**
     * May [doc] follow the last one accepted ([owners], [seq])? null: the very
     * first file. Throws [Refused] saying why not.
     */
    fun accept(doc: Doc, owners: List<Owner>?, seq: Long?) {
        if (owners == null) {
            val good = validSigners(doc, doc.owners)
            if (good.size < 2) throw Refused("le premier fichier demande 2 signatures de propriétaires distincts")
            if (good.none { doc.owner(it)?.role == "paper" }) throw Refused("le premier fichier demande la signature du code de secours")
            return
        }
        if (seq != null && doc.seq <= seq) throw Refused("numéro ${doc.seq} pas plus grand que $seq (rejeu)")
        val good = validSigners(doc, owners)
        if (good.isEmpty()) throw Refused("aucune signature valide d'un propriétaire")
        if (ownerSet(doc.owners) != ownerSet(owners) && good.size < 2) throw Refused("les propriétaires changent : 2 signatures distinctes sont nécessaires")
    }

    /** True when [doc] passes [accept]. */
    fun accepts(doc: Doc, owners: List<Owner>?, seq: Long?) = runCatching { accept(doc, owners, seq) }.isSuccess

    /**
     * The owners' fingerprint, shown on the phone that joins and in the Tower to
     * compare: SHA-256 of their canonical set (sorted by id), « 1a2b 3c4d 5e6f 7a8b ».
     */
    fun fingerprint(owners: List<Owner>): String {
        val list = JsonArray(owners.sortedBy { it.id }.map(::ownerJson))
        return Keys.sha256Hex(Canonical.bytes(list)).take(16).chunked(4).joinToString(" ")
    }

    // ---------------------------------------------------------------- making the next one (the Tower)

    fun ownerJson(o: Owner): JsonObject = buildJsonObject { put("id", o.id); put("role", o.role); put("pub", o.pub) }

    fun deviceJson(d: Device): JsonObject = buildJsonObject {
        put("name", d.name); put("app", d.app); put("state", d.state.key)
        put("updates", d.updates); put("installs", d.installs); put("tower", d.tower)
    }

    /** A new unsigned document: [seq], [issued] (ISO, UTC), the owners and devices. */
    fun unsigned(seq: Long, issued: String, owners: List<Owner>, devices: Map<String, JsonElement>): JsonObject = buildJsonObject {
        put("v", 1)
        put("seq", seq)
        put("issued", issued)
        put("owners", JsonArray(owners.map(::ownerJson)))
        put("devices", JsonObject(devices))
        put("sig", JsonArray(emptyList()))
    }

    /** The next document after [base] (seq + 1), its devices changed by [devices] and maybe its owners. */
    fun next(base: Doc, issued: String, owners: List<Owner> = base.owners, devices: (MutableMap<String, JsonElement>) -> Unit = {}): JsonObject {
        val list = (base.json["devices"] as? JsonObject).orEmpty().toMutableMap()
        devices(list)
        return unsigned(base.seq + 1, issued, owners, list)
    }

    /** One device's state changed (its other fields kept, unknown ones too). */
    fun withState(entry: JsonElement?, state: State): JsonObject =
        JsonObject((entry as? JsonObject).orEmpty() + ("state" to JsonPrimitive(state.key)))

    /** [json] with one more signature ([by], [sig]); the same signer again replaces its old one. */
    fun addSig(json: JsonObject, by: String, sig: String): JsonObject {
        val old = (json["sig"] as? JsonArray).orEmpty().filter { ((it as? JsonObject)?.get("by") as? JsonPrimitive)?.content != by }
        return JsonObject(json + ("sig" to JsonArray(old + buildJsonObject { put("by", by); put("sig", sig) })))
    }

    // ---------------------------------------------------------------- the enrollment QR

    /** What « Rejoindre la Tour » shows: {"device", "name", "app", "wulink_fpr"?}. */
    fun joinJson(device: String, name: String, app: String, wulinkFpr: String? = null): String = buildJsonObject {
        put("device", device); put("name", name); put("app", app)
        if (wulinkFpr != null) put("wulink_fpr", wulinkFpr)
    }.toString()

    data class Join(val device: String, val name: String, val app: String, val wulinkFpr: String?)

    /** A scanned (or pasted) enrollment code; null when it is not one. */
    fun readJoin(text: String): Join? = runCatching {
        val o = Canonical.parse(text.trim())
        val device = o.str("device")?.takeIf { Regex("[0-9a-f]{16,64}").matches(it) } ?: return null
        val app = o.str("app")?.takeIf { it in listOf("wuos", "wupad", "wustore") } ?: return null
        Join(device, o.str("name").orEmpty().take(60), app, o.str("wulink_fpr")?.takeIf { Regex("[0-9a-fA-F]{64}").matches(it) }?.lowercase())
    }.getOrNull()

    // ---------------------------------------------------------------- small readers

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.int(key: String): Long? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString && Canonical.isInteger(it.content) }?.content?.toLongOrNull()
}
