package app.wupad

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import java.io.File

/**
 * WuPad's keyboard settings handed to WuOS when it takes over (its guide, « Ton
 * clavier »): the style and colours (keyboard.json), the words learned, accents
 * and kaomoji. Read only, and only by an app signed with the same key as WuPad
 * (WuOS): anyone else gets nothing. Nothing is ever written or deleted here.
 *   call("export") → keyboard (keyboard.json, or absent), words (keyboard_words.txt, or absent),
 *                    correct, kaomoji (booleans)
 */
class KeyboardShare : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context ?: return null
        // Same signer as WuPad (our key), checked by Android itself.
        if (context.packageManager.checkSignatures(Binder.getCallingUid(), Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            throw SecurityException("Not allowed")
        }
        if (method != "export") return null
        fun read(name: String) = File(context.filesDir, name).takeIf { it.exists() && it.length() < MAX }?.readText()
        val prefs = Setup.keyboardPrefs(context)
        return Bundle().apply {
            read("keyboard.json")?.let { putString("keyboard", it) }
            read("keyboard_words.txt")?.let { putString("words", it) }
            putBoolean("correct", prefs.keyboardCorrect)
            putBoolean("kaomoji", prefs.keyboardKaomoji)
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

    private companion object {
        /** A settings file, a list of words: never more than this (a bundle has its limits). */
        const val MAX = 400_000L
    }
}
