package app.wuos.security

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process

/**
 * The MemoCat account's key for the keyboard's 🎤 (it runs in a process of
 * its own, the key is kept by WuOS's main one). WuOS only: anyone else,
 * even one of our apps, gets a SecurityException.
 *   call("token") → extras "token", or none when not signed in
 */
class DictationProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != Process.myUid()) throw SecurityException("WuOS only")
        if (method != "token") return null
        val token = Vault(context!!.applicationContext).token ?: return Bundle()
        return Bundle().apply { putString("token", token) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
