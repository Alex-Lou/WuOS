package app.wuos.system

import android.annotation.SuppressLint
import android.content.Context
import app.wuos.dash.Journal
import app.wuos.home.Layout
import app.wuos.home.Prefs
import app.wuos.keyboard.HerKeyboard
import app.wuos.keyboard.KeyboardChoice
import app.wuos.panel.ShieldPrefs
import app.wuos.panel.ToolsPrefs
import app.wuos.phone.ThreadChoices
import app.wuos.remote.ProfileStore
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * At each start of WuOS's main process, off the screen's thread: the
 * settings WuOS keeps are read once, as WuOS reads them. One that truly
 * does not read (not merely a field WuOS does not know: those are skipped,
 * as WuOS skips them) is copied to filesDir/broken/<name>-<time>, then only
 * that one starts afresh, and the health journal says so. Read twice, two
 * seconds apart, before anything is done: a file being written is never
 * taken for a broken one. Stores that already mend themselves (Android's
 * own preferences, the remote's profiles, the learned words) are only
 * noted. The rules are plain Kotlin, tested (StoreCheckTest).
 */
object StoreCheck {
    enum class Verdict { MISSING, FINE, BROKEN }

    /** As WuOS's JsonStore reads them: fields it does not know are skipped, never an error. */
    private val json = Json { ignoreUnknownKeys = true }

    /** [text] (null: no file) read by [parse]. */
    fun verdict(text: String?, parse: (String) -> Unit): Verdict = when {
        text == null -> Verdict.MISSING
        runCatching { parse(text) }.isSuccess -> Verdict.FINE
        else -> Verdict.BROKEN
    }

    /** Only when it was broken both times, and did not change in between: then it is truly broken. */
    fun shouldRepair(first: Verdict, second: Verdict, sameText: Boolean) =
        first == Verdict.BROKEN && second == Verdict.BROKEN && sameText

    /** A JSON value of [serializer], read as WuOS reads it. */
    fun <T> parser(serializer: KSerializer<T>): (String) -> Unit = { json.decodeFromString(serializer, it) }

    private class Store(val label: String, val file: String, val parse: (String) -> Unit)

    /** The files WuOS relies on, in filesDir (JsonStore): absent or broken, WuOS starts from the defaults. */
    private val files = listOf(
        Store("réglages de l'accueil", "prefs.json", parser(Prefs.serializer())),
        Store("disposition de l'accueil", "layout.json", parser(Layout.serializer())),
        Store("choix du clavier", "keyboard.json", parser(KeyboardChoice.serializer())),
        Store("« Son clavier »", "son_clavier.json", parser(HerKeyboard.serializer())),
        Store("bouclier", "shield.json", parser(ShieldPrefs.serializer())),
        Store("outils", "tools.json", parser(ToolsPrefs.serializer())),
        Store("fils de messages", "threads.json", parser(ThreadChoices.serializer())),
    )

    /** Android's own preference files (they mend themselves: an unreadable one is read as empty). */
    private val xmlPrefs = listOf("wuos", "remote", "keyboard", "notifications", "voice", "safety")

    fun run(context: Context) {
        for (s in files) runCatching { checkFile(context, s) }
        runCatching { checkRemote(context) }
        for (name in xmlPrefs) runCatching { checkXml(context, name) }
    }

    private fun read(f: File): String? = if (f.exists()) runCatching { f.readText() }.getOrNull() else null

    private fun twice(read: () -> String?, parse: (String) -> Unit): String? {
        val first = read()
        val a = verdict(first, parse)
        if (a != Verdict.BROKEN) return null
        Thread.sleep(2000)
        val second = read()
        return if (shouldRepair(a, verdict(second, parse), first == second)) first else null
    }

    private fun checkFile(context: Context, s: Store) {
        val f = File(context.filesDir, s.file)
        if (f.length() > 4_000_000) return // not a settings file any more: not ours to judge
        val broken = twice({ read(f) }, s.parse) ?: return
        val kept = backUp(context, s.file, f) ?: return // no copy, nothing removed
        // WuOS may have saved fresh settings meanwhile: then they stay, nothing is removed.
        if (read(f) != broken || !f.delete()) return
        said(context, s.label, "${s.file} illisible : mis de côté dans ${kept.path}, repart des réglages par défaut.")
    }

    /** The remote's paired PCs (a JSON list in its preferences): unreadable, put aside and forgotten. */
    @SuppressLint("ApplySharedPref")
    private fun checkRemote(context: Context) {
        val prefs = context.getSharedPreferences("remote", Context.MODE_PRIVATE)
        val known = parser(ListSerializer(JsonElement.serializer()))
        val text = twice({ prefs.getString("known", null) }, known)
        if (text != null) {
            val kept = backUpText(context, "remote-known", text)
            if (kept != null && prefs.edit().remove("known").commit()) {
                said(context, "PC appairés de la télécommande", "Liste illisible : mise de côté dans ${kept.path}, à appairer de nouveau.")
            }
        }
        // Its profiles mend themselves (a copy under « profiles_backup »): only said, once per broken text.
        val profiles = prefs.getString("profiles", null) ?: return
        if (ProfileStore.load(profiles, null).corrupt && once(context, "profiles", profiles.hashCode().toString())) {
            said(context, "profils de manette", "Illisibles : la télécommande en a gardé une copie et repart des profils de départ.")
        }
    }

    /** Android's preference file [name] unreadable: Android already starts it empty; a copy kept, and said once. */
    private fun checkXml(context: Context, name: String) {
        val dir = File(context.applicationInfo.dataDir, "shared_prefs")
        val f = File(dir, "$name.xml")
        if (!f.exists() || File(dir, "$name.xml.bak").exists()) return // absent, or being written right now
        val text = twice({ read(f) }) { xml(it) } ?: return
        if (!once(context, "xml-$name", "${f.length()}-${f.lastModified()}")) return
        val kept = backUpText(context, "$name.xml", text)
        said(context, "préférences « $name »", "Fichier illisible (Android le relit vide)" + (kept?.let { ", copie dans ${it.path}" } ?: "") + ".")
    }

    private fun xml(text: String) {
        val p = android.util.Xml.newPullParser()
        p.setInput(text.reader())
        while (p.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) Unit
    }

    /** True the first time [stamp] is seen for [key]: a broken thing that stays is said once. */
    private fun once(context: Context, key: String, stamp: String): Boolean {
        val p = context.getSharedPreferences("health", Context.MODE_PRIVATE)
        if (p.getString("said-$key", null) == stamp) return false
        p.edit().putString("said-$key", stamp).apply()
        return true
    }

    private fun said(context: Context, what: String, details: String) {
        CrashJournal.repaired(context, what, details)
        runCatching { Journal.warn(context, "Santé", "Réglage réparé : $what. $details") }
    }

    private fun brokenDir(context: Context) = File(context.filesDir, "broken").apply { mkdirs() }

    private fun stamp() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())

    private fun backUp(context: Context, name: String, f: File): File? = runCatching {
        File(brokenDir(context), "$name-${stamp()}").also { f.copyTo(it, overwrite = true); prune(context) }
    }.getOrNull()

    private fun backUpText(context: Context, name: String, text: String): File? = runCatching {
        File(brokenDir(context), "$name-${stamp()}").also { it.writeText(text); prune(context) }
    }.getOrNull()

    /** The 20 newest copies kept. */
    private fun prune(context: Context) {
        val all = brokenDir(context).listFiles()?.sortedBy { it.lastModified() } ?: return
        all.dropLast(20).forEach { it.delete() }
    }
}
