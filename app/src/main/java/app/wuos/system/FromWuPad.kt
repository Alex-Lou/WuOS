package app.wuos.system

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import app.wuos.keyboard.KeyboardChoice
import app.wuos.keyboard.Learned
import java.io.File

/**
 * WuPad (the keyboard on its own) already on the phone: WuOS's keyboard takes
 * over, with WuPad's settings (its style and colours, its words learned,
 * accents, kaomoji). Read from WuPad only when it is signed with our key;
 * each file checked before it is written; the words learned merged with
 * WuOS's own, never written over. WuPad itself is left as it is.
 */
object FromWuPad {
    const val PACKAGE = "app.wupad"
    private val SHARE = Uri.parse("content://app.wupad.keyboard")

    /** WuPad installed, and ours (same key). */
    fun present(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        context.packageManager.checkSignatures(PACKAGE, context.packageName) == PackageManager.SIGNATURE_MATCH
    }.getOrDefault(false)

    /** What was taken, for the guide. */
    data class Taken(val look: Boolean, val words: Int, val correct: Boolean, val kaomoji: Boolean)

    /** Takes WuPad's style, colours and words; gives back accents and kaomoji for WuOS's settings. Null if WuPad gave nothing. Off the main thread. */
    fun take(context: Context): Taken? = runCatching {
        if (!present(context)) return null
        val b = context.contentResolver.call(SHARE, "export", null, null) ?: return null
        var look = false
        b.getString("keyboard")?.let { json ->
            // Only a keyboard.json that reads as one is kept.
            val choice = runCatching { kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(KeyboardChoice.serializer(), json) }.getOrNull()
            if (choice != null) { KeyboardChoice.save(context, choice.migrated()); look = true }
        }
        var words = 0
        b.getString("words")?.let { text ->
            val theirs = Learned.read(text)
            val file = File(context.filesDir, Learned.FILE)
            val mine = Learned.load(file)
            mine.absorb(theirs)
            mine.save(file)
            words = text.lineSequence().count { it.startsWith("w\t") }
        }
        Taken(look, words, b.getBoolean("correct", true), b.getBoolean("kaomoji", false))
    }.getOrNull()
}
