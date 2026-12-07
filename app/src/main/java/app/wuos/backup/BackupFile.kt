package app.wuos.backup

import app.wuos.home.Layout
import app.wuos.keyboard.Learned
import app.wuos.passwords.Plain
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * What a « Sauvegarde et transfert » file holds, once opened: WuOS's own
 * settings files (by name, their bytes in base64), the vault's passwords in
 * clear (null when exported without them), and a few words to show before
 * « Remplacer » (when, which phone, the names of the apps placed).
 */
@Serializable
data class Bundle(
    val createdAt: Long,
    val phone: String = "",
    val wuos: String = "",
    val files: Map<String, String> = emptyMap(),
    val passwords: List<Plain>? = null,
    /** Package → its name on the old phone: an app to install is then told by name, not by package. */
    val labels: Map<String, String> = emptyMap(),
)

/** What the import screen tells before « Remplacer ». */
data class Summary(
    val createdAt: Long,
    val phone: String,
    val apps: Int,
    /** Placed on the old phone, not installed here (package names, in the layout's order). */
    val missing: List<String>,
    val words: Int,
    /** Null: the backup was made without the passwords. */
    val passwords: Int?,
)

/**
 * WuOS's backup file: pure Kotlin (no Android), so the tests check it whole.
 *
 * The file: a 40-byte header, then the ciphertext.
 *   « WUOSBK1 » (7 bytes) · version (1 byte) · PBKDF2 iterations (int, big-endian)
 *   · salt (16 bytes) · AES-GCM IV (12 bytes)
 * The key: PBKDF2WithHmacSHA256(password, salt, iterations) → AES-256-GCM.
 * The header is the cipher's associated data: a byte changed in it fails
 * like a byte changed in the ciphertext. Iterations are in the header so a
 * later WuOS can raise them and still open old files.
 */
object BackupFile {
    private val MAGIC = "WUOSBK1".toByteArray(Charsets.US_ASCII)
    const val VERSION = 1
    /** OWASP's figure for PBKDF2-HMAC-SHA256 (2023); a second or two on a phone, once per export or import. */
    const val ITERATIONS = 600_000
    /** Below this a file is refused (never weaker than asked); above the max, a forged header could freeze the phone. */
    const val MIN_ITERATIONS = 310_000
    private const val MAX_ITERATIONS = 10_000_000
    private const val SALT = 16
    private const val IV = 12
    const val HEADER = 7 + 1 + 4 + SALT + IV
    /** The shortest password accepted at export. */
    const val MIN_PASSWORD = 8

    /**
     * The files of filesDir that make WuOS « the same » on another phone. Only these are
     * ever written at import, whatever a file claims to hold: a forged backup can't write elsewhere.
     */
    val FILES = listOf(
        "layout.json", // the home: drawers, dock, favourites, free zone, hidden apps
        "prefs.json", // Personnaliser, the widgets' order and sizes, the companion…
        "tools.json", // the panel's tools (torch, écran nuit, son boosté, luminosité par appli)
        "shield.json", // the Bouclier: only the apps left outside it (see [forExport])
        "keyboard.json", // the keyboard's style ([app.wuos.keyboard.KeyboardChoice])
        Learned.FILE, // the words the keyboard learned
        "keyboard_touch.txt", // where this person touches the keys ([app.wuos.keyboard.TouchModel.FILE])
    )

    private val json = Json { ignoreUnknownKeys = true }

    // ---- the file

    data class Header(val version: Int, val iterations: Int, val salt: ByteArray, val iv: ByteArray)

    /** The header, or null when [file] doesn't start like a WuOS backup (whatever its version). */
    fun header(file: ByteArray): Header? {
        if (file.size < HEADER || !file.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) return null
        val b = ByteBuffer.wrap(file, MAGIC.size, HEADER - MAGIC.size)
        val version = b.get().toInt() and 0xFF
        val iterations = b.int
        val salt = ByteArray(SALT).also { b.get(it) }
        val iv = ByteArray(IV).also { b.get(it) }
        return Header(version, iterations, salt, iv)
    }

    fun isBackup(file: ByteArray) = header(file) != null

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try { return SecretKeySpec(bytes, "AES") } finally { bytes.fill(0) }
        } finally {
            spec.clearPassword()
        }
    }

    /** [plain] sealed with [password] (neither is changed: the caller wipes them). */
    fun seal(plain: ByteArray, password: CharArray, iterations: Int = ITERATIONS, random: SecureRandom = SecureRandom()): ByteArray {
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER).put(MAGIC).put(VERSION.toByte()).putInt(iterations).put(salt).put(iv).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        cipher.updateAAD(header)
        return header + cipher.doFinal(plain)
    }

    /** What opening a file gave. */
    sealed interface Opened {
        class Ok(val plain: ByteArray) : Opened
        /** Not a WuOS backup at all. */
        data object NotBackup : Opened
        /** Made by a newer WuOS: update WuOS first. */
        data object Newer : Opened
        /** The wrong password, or a file damaged on the way: GCM can't tell them apart, and neither can we. */
        data object WrongPassword : Opened
    }

    fun open(file: ByteArray, password: CharArray): Opened {
        val h = header(file) ?: return Opened.NotBackup
        if (h.version > VERSION) return Opened.Newer
        if (h.version < 1 || h.iterations !in MIN_ITERATIONS..MAX_ITERATIONS) return Opened.WrongPassword
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(password, h.salt, h.iterations), GCMParameterSpec(128, h.iv))
            cipher.updateAAD(file, 0, HEADER)
            Opened.Ok(cipher.doFinal(file, HEADER, file.size - HEADER))
        } catch (e: AEADBadTagException) {
            Opened.WrongPassword
        }
    }

    // ---- the bundle inside

    fun encode(bundle: Bundle): ByteArray = json.encodeToString(Bundle.serializer(), bundle).toByteArray()

    /** Null when the text isn't a bundle (a file sealed right but not by WuOS). */
    fun decode(plain: ByteArray): Bundle? = runCatching { json.decodeFromString(Bundle.serializer(), String(plain)) }.getOrNull()

    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    fun unb64(text: String): ByteArray = Base64.getDecoder().decode(text)

    /** The bundle's files, decoded, only those of [FILES]. Throws on bad base64 (then nothing is written). */
    fun filesOf(bundle: Bundle): Map<String, ByteArray> = bundle.files.filterKeys { it in FILES }.mapValues { unb64(it.value) }

    // ---- what is kept of each file, and how it meets this phone's

    /**
     * A file as it goes into the backup. The Bouclier: only the apps left outside it (whether it
     * runs, its list's date and its counters belong to this phone). The tools: without the
     * brightness to give back (this phone's, the moment an app changed it).
     */
    fun forExport(name: String, bytes: ByteArray): ByteArray = when (name) {
        SHIELD -> JsonObject(obj(bytes).filterKeys { it == EXCLUDED }).toString().toByteArray()
        TOOLS -> JsonObject(obj(bytes) - BRIGHTNESS_BEFORE).toString().toByteArray()
        else -> bytes
    }

    /**
     * What to write on this phone for [name]: the backup's [incoming] (null: the backup has none),
     * met with this phone's [existing]. Null: delete the file (« Remplacer »: absent there, absent here).
     * A JSON file that doesn't read throws: the import then stops before writing anything.
     */
    fun forImport(name: String, incoming: ByteArray?, existing: ByteArray?): ByteArray? = when (name) {
        SHIELD -> {
            val mine = existing?.let { runCatching { obj(it) }.getOrNull() } ?: JsonObject(emptyMap())
            val theirs = incoming?.let { obj(it)[EXCLUDED] }
            JsonObject(mine - EXCLUDED + listOfNotNull(theirs?.let { EXCLUDED to it })).toString().toByteArray()
        }
        TOOLS -> {
            val mine = existing?.let { runCatching { obj(it) }.getOrNull() }?.get(BRIGHTNESS_BEFORE)
            if (incoming == null && mine == null) null
            else JsonObject((incoming?.let { obj(it) } ?: JsonObject(emptyMap())) - BRIGHTNESS_BEFORE + listOfNotNull(mine?.let { BRIGHTNESS_BEFORE to it }))
                .toString().toByteArray()
        }
        else -> incoming?.also { if (name.endsWith(".json")) obj(it) }
    }

    private fun obj(bytes: ByteArray): JsonObject = json.parseToJsonElement(String(bytes)).jsonObject

    private const val SHIELD = "shield.json"
    private const val TOOLS = "tools.json"
    private const val EXCLUDED = "excluded"
    private const val BRIGHTNESS_BEFORE = "brightnessBefore"

    // ---- for the person

    /** What [bundle] holds, against the apps installed here ([installed]: package names, WuOS's own screens included). */
    fun summary(bundle: Bundle, installed: Set<String>): Summary {
        val files = runCatching { filesOf(bundle) }.getOrDefault(emptyMap())
        val layout = files["layout.json"]?.let { runCatching { json.decodeFromString(Layout.serializer(), String(it)) }.getOrNull() }
        val placed = layout?.let { l -> (l.dock + l.favorites + l.free.filterNotNull() + l.drawers.flatMap { it.apps }).distinct() }.orEmpty()
        val words = files[Learned.FILE]?.let { Learned.read(String(it)).words().size } ?: 0
        return Summary(bundle.createdAt, bundle.phone, placed.size, placed.filter { it !in installed }, words, bundle.passwords?.size)
    }

    /** 0: too short; 1 weak; 2 fair; 3 strong. Length counts most: a long sentence beats « P@ss1 ». */
    fun strength(password: CharSequence): Int {
        if (password.length < MIN_PASSWORD) return 0
        val kinds = listOf<(Char) -> Boolean>(Char::isLowerCase, Char::isUpperCase, Char::isDigit, { c: Char -> !c.isLetterOrDigit() })
            .count { kind -> password.any(kind) }
        return when {
            password.length >= 20 || (password.length >= 14 && kinds >= 3) -> 3
            password.length >= 12 || kinds >= 3 -> 2
            else -> 1
        }
    }
}
