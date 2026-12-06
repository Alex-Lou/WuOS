package app.wuos.keyboard

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * MemoChat's kaomoji and Cybwuji, proposed above the keys (Réglages ›
 * Clavier › « Kaomoji », off unless turned on: Ilya's phone). The same
 * rules as MemoChat's kaomoji.ts, all on the phone: nothing typed leaves it.
 *  - The last word typed is one of a mood's words (exactly, accents counted):
 *    its first 8 kaomoji; a tap writes one instead of the word, and a space.
 *  - The text ends with one of its signs (« ( ^ = ʕ ฅ »), alone or after a space: the faces
 *    begun; a tap writes one instead of that sign, and a space.
 *  - In MemoChat and MemoCat only, a Cybwuji's word: its codes « ✦qui.geste »
 *    (drawn by MemoChat when the message is the code alone), without a space.
 * The list is the export published by Usy2 with the site (memocat.fr/kaomoji.json,
 * at each deploy): a copy in the APK (assets/kaomoji.json, with its MIT notice),
 * the newer one from our server kept on the phone.
 */
object Kaomoji {
    data class Mood(val words: Set<String>, val kaomoji: List<String>)
    data class Gesture(val code: String, val words: Set<String>)
    data class Character(val who: String, val gestures: List<Gesture>)
    data class Data(val moods: List<Mood>, val signs: Set<String>, val begun: List<String>, val cybwuji: List<Character>, val suggested: Int = MAX)

    /** What the bar offers: [typed] (just before the cursor) is replaced by the one touched. */
    data class Offer(val typed: String, val choices: List<String>) {
        /** A Cybwuji code: no space after it (MemoChat draws the message that is the code alone). */
        fun spaced(choice: String) = !choice.startsWith(CYB)
    }

    const val CYB = "✦"
    private const val MAX = 8

    /** The apps where a Cybwuji code becomes a drawing. */
    val CYB_APPS = setOf("com.memocat.messenger", "com.memocat.mobile")

    fun offer(data: Data, before: String, cybwuji: Boolean): Offer? {
        // A sign (one character, or two for some): alone or after a space.
        data.signs.firstOrNull { s -> before.endsWith(s) && (before.length == s.length || before[before.length - s.length - 1].isWhitespace()) }?.let { sign ->
            if (data.begun.isNotEmpty()) return Offer(sign, data.begun.take(MAX))
        }
        val word = before.takeLastWhile { it.isLetter() || it == '\'' || it == '’' || it == '-' }
        if (word.isEmpty() || !word.any { it.isLetter() }) return null
        // As MemoChat: lower case, accents kept (the typographic apostrophe read as the plain one).
        val key = word.lowercase().replace('’', '\'')
        val faces = data.moods.firstOrNull { key in it.words }?.kaomoji.orEmpty().take(data.suggested)
        val codes = if (cybwuji) data.cybwuji.flatMap { c -> c.gestures.filter { key in it.words }.map { it.code } } else emptyList()
        val all = (faces + codes).distinct()
        return if (all.isEmpty()) null else Offer(word, all)
    }

    /** The export (format 1); null if it is not that. */
    fun parse(text: String): Data? = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        if (o["format"]?.jsonPrimitive?.contentOrNull != "1") return null
        fun strings(a: Any?) = (a as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank) }.orEmpty()
        val moods = (o["moods"] as? JsonArray).orEmpty().map { m ->
            val mo = m.jsonObject
            Mood(strings(mo["words"]).map { it.lowercase() }.toSet(), strings(mo["kaomoji"]))
        }.filter { it.words.isNotEmpty() && it.kaomoji.isNotEmpty() }
        val cyb = (o["cybwuji"] as? JsonArray).orEmpty().mapNotNull { c ->
            val co = c as? JsonObject ?: return@mapNotNull null
            val who = co["who"]?.jsonPrimitive?.contentOrNull?.takeIf { CODE.matches(it) } ?: return@mapNotNull null
            val gestures = (co["gestures"] as? JsonArray).orEmpty().mapNotNull { g ->
                val go = g as? JsonObject ?: return@mapNotNull null
                val id = go["id"]?.jsonPrimitive?.contentOrNull?.takeIf { CODE.matches(it) } ?: return@mapNotNull null
                // Its code as given (already made by Usy2), only if it is exactly « ✦qui.geste ».
                val code = go["code"]?.jsonPrimitive?.contentOrNull ?: "$CYB$who.$id"
                if (code != "$CYB$who.$id") return@mapNotNull null
                Gesture(code, strings(go["words"]).map { it.lowercase() }.toSet())
            }
            Character(who, gestures)
        }
        val begun = o["begun"] as? JsonObject
        val signs = strings(begun?.get("signs")).filter { it.length <= 2 }.toSet()
        val suggested = o["suggested"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.coerceIn(1, 20) ?: MAX
        Data(moods, signs, strings(begun?.get("kaomoji")), cyb, suggested)
    }.getOrNull()

    /** A code's part: plain letters, digits, « - » or « _ » (nothing else is written in the text). */
    private val CODE = Regex("^[A-Za-z0-9_-]{1,32}$")

    // ── Where the list comes from ──

    /** Our server's export (republished at each deploy of Usy2). */
    const val URL_EXPORT = "https://memocat.fr/kaomoji.json"
    private const val MAX_BYTES = 2_000_000
    private const val EVERY_MS = 24 * 60 * 60 * 1000L

    @Volatile private var lastTry = 0L

    private fun cached(context: Context) = File(context.filesDir, "kaomoji.json")

    /** The newer list kept on the phone, else the APK's copy; null if there is neither. */
    fun load(context: Context): Data? =
        runCatching { cached(context).takeIf { it.exists() }?.readText()?.let(::parse) }.getOrNull()
            ?: runCatching { context.assets.open("kaomoji.json").bufferedReader().use { it.readText() }.let(::parse) }.getOrNull()

    /** At most once a day: the export from our server, kept if it reads well. Gives it back when new. Never on the main thread. */
    fun refresh(context: Context): Data? = runCatching {
        val file = cached(context)
        val now = System.currentTimeMillis()
        if (file.exists() && now - file.lastModified() < EVERY_MS) return null
        // Not there yet on the server: asked again in an hour, not at each field.
        if (now - lastTry < 3_600_000L) return null
        lastTry = now
        val c = URL(URL_EXPORT).openConnection() as HttpURLConnection
        c.connectTimeout = 5000; c.readTimeout = 10000
        try {
            if (c.responseCode != 200) { file.takeIf { it.exists() }?.setLastModified(System.currentTimeMillis()); return null }
            val out = java.io.ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); if (out.size() > MAX_BYTES) return null
                }
            }
            val bytes = out.toByteArray()
            val text = String(bytes, Charsets.UTF_8)
            val data = parse(text) ?: return null
            val tmp = File(file.path + ".tmp"); tmp.writeText(text); tmp.renameTo(file)
            data
        } finally { c.disconnect() }
    }.getOrNull()
}
