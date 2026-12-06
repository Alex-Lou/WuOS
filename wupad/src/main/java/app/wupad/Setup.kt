package app.wupad

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import app.wuos.BuildConfig
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import app.wuos.keyboard.ColourMode
import app.wuos.keyboard.KeyboardChoice
import app.wuos.keyboard.KeyboardStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

/**
 * Where WuPad stands in Android: switched on in the list of keyboards
 * ([enabled]), the keyboard in use ([chosen]). Read again each time WuPad's
 * screen comes back: the person may change it in Android meanwhile.
 */
object Setup {
    private fun imm(context: Context) = context.getSystemService(InputMethodManager::class.java)

    /** WuPad's id for Android (« app.wupad/app.wuos.keyboard.WuKeyboard »), once switched on. */
    fun id(context: Context): String? =
        runCatching { imm(context)?.enabledInputMethodList?.firstOrNull { it.packageName == context.packageName }?.id }.getOrNull()

    fun enabled(context: Context) = id(context) != null

    fun chosen(context: Context): Boolean = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/') == context.packageName
    }.getOrDefault(false)

    /** Android's list of keyboards (to switch WuPad on, or another one off). */
    fun openKeyboardList(context: Context) = start(context, Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))

    /** Android's small window « Choisir le clavier ». */
    fun openPicker(context: Context) { runCatching { imm(context)?.showInputMethodPicker() } }

    /** WuPad's languages in Android (French AZERTY, Spanish QWERTY, or both). */
    fun openLanguages(context: Context) {
        val id = id(context) ?: return openKeyboardList(context)
        start(context, Intent(Settings.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS).putExtra(Settings.EXTRA_INPUT_METHOD_ID, id))
    }

    private fun start(context: Context, intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    // ── WuPad's own little memory ──

    private fun prefs(context: Context) = context.getSharedPreferences("wupad", Context.MODE_PRIVATE)
    fun guided(context: Context) = prefs(context).getBoolean("guided", false)
    fun setGuided(context: Context, done: Boolean) = prefs(context).edit().putBoolean("guided", done).apply()

    /** The keyboard's settings (prefs.json, the file the keyboard reads, as in WuOS). */
    private fun store(context: Context) = JsonStore(context, "prefs.json", Prefs.serializer())
    fun keyboardPrefs(context: Context): Prefs = store(context).load() ?: Prefs(keyboardCorrect = true).also { store(context).save(it) }
    fun saveKeyboardPrefs(context: Context, p: Prefs) = store(context).save(p)

    /**
     * The first time (no keyboard.json yet): the « Patounes » style in its own colours,
     * written before the keyboard ever opens, so it shows from the very first try.
     */
    fun firstLook(context: Context) {
        if (java.io.File(context.filesDir, "keyboard.json").exists()) return
        KeyboardChoice.save(context, KeyboardChoice(style = KeyboardStyle.PAWS, colours = ColourMode.ORIGINAL))
    }

    // ── Updates: our server, as for our other apps ──

    private const val SERVER = "https://apps.memocat.fr/wupad/"

    /** A newer WuPad on our server: its APK's address; null if none (or no network, or a local build). */
    suspend fun newer(): String? = withContext(Dispatchers.IO) {
        if (!BuildConfig.FROM_CI) return@withContext null
        runCatching {
            val c = URL(SERVER + "latest.json").openConnection() as HttpURLConnection
            c.connectTimeout = 5000; c.readTimeout = 5000
            try {
                if (c.responseCode != 200) return@runCatching null
                val o = Json.parseToJsonElement(c.inputStream.bufferedReader().readText()).jsonObject
                val build = o["build"]?.jsonPrimitive?.int ?: return@runCatching null
                val apk = o["apk"]?.jsonPrimitive?.content?.takeIf { Regex("^[A-Za-z0-9._-]+\\.apk$").matches(it) } ?: return@runCatching null
                if (build > BuildConfig.BUILD_NUMBER) SERVER + apk else null
            } finally { c.disconnect() }
        }.getOrNull()
    }
}
