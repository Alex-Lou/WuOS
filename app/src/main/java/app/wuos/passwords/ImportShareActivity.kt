package app.wuos.passwords

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/**
 * WuOS in Android's « Partager » list for password files: Google's or
 * Chrome's « Exporter les mots de passe » hands its file here, and WuOS opens
 * « Mots de passe » on the list to tick, without a download to look for.
 * Nothing is read here: the file goes on to WuOS (its permission with it),
 * which reads it in memory only after the fingerprint.
 */
class ImportShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            @Suppress("DEPRECATION")
            val uri: Uri? = when (intent?.action) {
                Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM)
                Intent.ACTION_VIEW -> intent.data
                else -> null
            }
            val text = if (uri == null && intent?.action == Intent.ACTION_SEND) intent.getStringExtra(Intent.EXTRA_TEXT)?.take(MAX) else null
            if (uri != null || !text.isNullOrBlank()) {
                PasswordsInbox.put(uri, text)
                startActivity(
                    Intent(this, app.wuos.MainActivity::class.java)
                        .putExtra(PasswordsInbox.EXTRA, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .apply { if (uri != null) setDataAndType(uri, intent.type) },
                )
            }
        }
        finish()
    }

    private companion object {
        const val MAX = 5 * 1024 * 1024
    }
}

/** The file (or text) shared to WuOS, waiting for « Mots de passe » to take it: in memory, once. */
object PasswordsInbox {
    const val EXTRA = "wuos.passwords.import"

    private var uri: Uri? = null
    private var text: String? = null

    @Synchronized fun put(uri: Uri?, text: String?) {
        this.uri = uri
        this.text = text
    }

    /** What waits, then nothing. */
    @Synchronized fun take(): Pair<Uri?, String?>? {
        val got = if (uri != null || text != null) uri to text else null
        uri = null
        text = null
        return got
    }

    @Synchronized fun waiting() = uri != null || text != null
}
