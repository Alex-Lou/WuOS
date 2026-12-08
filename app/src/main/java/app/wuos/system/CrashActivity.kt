package app.wuos.system

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.wuos.BuildConfig
import app.wuos.apps.Family
import app.wuos.apps.FamilyTrust
import app.wuos.gallery.Media
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What WuOS shows when it crashes, before Android gets involved: WuOS's
 * own process is already gone (so nothing stays stuck), this screen runs
 * in a process of its own (« :crash ») with plain Android views (the less
 * it needs, the surer it shows). It offers Android's home screen, WuOS
 * again, and the report: copied, saved (in Fold-Up when it's there), noted
 * in Kit-nNote, or shared.
 */
class CrashActivity : Activity() {
    private var report = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        report = runCatching { file(this).readText() }.getOrNull() ?: intent.getStringExtra(EXTRA) ?: "(rapport introuvable)"
        setContentView(screen())
        // Android's own logs of the process that crashed (an app may read its own), kept short: its
        // warnings and errors in the 10 s before, no noise (CrashLogs). Added once read.
        val crashed = runCatching { meta(this).readText().split('\t').let { it[0].toInt() to it[1].toLong() } }.getOrNull()
        if (crashed != null) Thread {
            val lines = runCatching {
                val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "threadtime", "-v", "epoch", "-t", "3000"))
                CrashLogs.keep(p.inputStream.bufferedReader().readText(), crashed.first, crashed.second)
            }.getOrNull()
            if (!lines.isNullOrEmpty()) runOnUiThread {
                report += "\n\n--- Journaux Android (avant le plantage) ---\n" + lines.joinToString("\n")
                text?.text = report
            }
        }.start()
    }

    private var text: TextView? = null

    private fun screen(): ScrollView {
        val d = resources.displayMetrics.density
        fun px(dp: Int) = (dp * d).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(22), px(40), px(22), px(28))
            setBackgroundColor(BG)
        }
        fun words(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, px(12))
        }
        fun button(label: String, main: Boolean, onClick: () -> Unit) = Button(this).apply {
            text = label; isAllCaps = false; textSize = 16f
            setTextColor(if (main) ON_TEAL else Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = px(16).toFloat(); setColor(if (main) TEAL else CARD) }
            setOnClickListener { runCatching(onClick) }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, px(54)).apply { bottomMargin = px(10) }
        }
        column.addView(words("WuOS a planté", 26f, Color.WHITE, bold = true))
        column.addView(words(
            "WuOS s'est fermé de lui-même pour que ton téléphone reste utilisable. " +
                "Passe à l'accueil d'Android, ou relance WuOS. Le rapport ci-dessous dit ce qui s'est passé.",
            16f, MUTED,
        ))
        column.addView(button("Passer à l'accueil d'Android", true) { androidHome() })
        column.addView(button("Relancer WuOS", false) { restart() })
        column.addView(button("Copier le rapport", false) { copy() })
        column.addView(button("Enregistrer dans un fichier", false) { save() })
        if (FamilyTrust.isFamily(this, Family.NOTES)) column.addView(button("Noter dans Kit-nNote", false) { note() })
        column.addView(button("Partager le rapport", false) { share() })
        text = TextView(this).apply {
            text = report; textSize = 11f; setTextColor(Color.rgb(0xC8, 0xD2, 0xDC)); typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            background = GradientDrawable().apply { cornerRadius = px(12).toFloat(); setColor(CARD) }
            setPadding(px(12), px(12), px(12), px(12))
            gravity = Gravity.START
        }
        column.addView(text, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8) })
        return ScrollView(this).apply { setBackgroundColor(BG); addView(column) }
    }

    private fun androidHome() {
        val other = Device.otherHomeIntent(this)
        if (other == null || runCatching { startActivity(other) }.isFailure) startActivity(Device.homeSettings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun restart() {
        packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }
        finish()
    }

    private fun copy() {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Rapport WuOS", report))
        if (Build.VERSION.SDK_INT < 33) say("Rapport copié")
    }

    /**
     * Fold-Up there (the real one): kept in Téléchargements/WuOS, then Fold-Up opens on it (to move it, rename it…).
     * Otherwise Android asks where (no permission needed); written in [onActivityResult].
     */
    private fun save() {
        val name = "wuos-plantage-" + SimpleDateFormat("yyyy-MM-dd-HH'h'mm", Locale.FRANCE).format(Date()) + ".txt"
        if (inFoldUp(name)) return
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain").putExtra(Intent.EXTRA_TITLE, name), SAVE)
    }

    /** True once the report is in Téléchargements/WuOS and Fold-Up shows it; false (nothing left behind) to ask Android instead. */
    private fun inFoldUp(name: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !FamilyTrust.isFamily(this, Family.FILES)) return false
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/WuOS")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val r = contentResolver
        val uri = runCatching { r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) }.getOrNull() ?: return false
        val written = runCatching {
            r.openOutputStream(uri)?.use { it.write(report.toByteArray()) } ?: error("not writable")
            r.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        }.isSuccess
        if (!written) { runCatching { r.delete(uri, null, null) }; return false }
        @Suppress("DEPRECATION")
        val path = File(Environment.getExternalStorageDirectory(), Environment.DIRECTORY_DOWNLOADS + "/WuOS/" + name).path
        say("Rapport enregistré dans Téléchargements/WuOS")
        Media.inFoldUp(this, path)?.let { runCatching { startActivity(it) } }
        return true
    }

    /** Kit-nNote makes a note of it (only the real Kit-nNote: the button shows only then). */
    private fun note() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(Family.NOTES)
            .putExtra(Intent.EXTRA_SUBJECT, "Rapport de plantage WuOS")
            .putExtra(Intent.EXTRA_TEXT, report.take(MAX_SHARE))
        if (runCatching { startActivity(send) }.isFailure) say("Kit-nNote ne répond pas")
    }

    @Deprecated("Plain Activity on purpose: nothing more to load")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != SAVE || resultCode != RESULT_OK || uri == null) return
        val done = runCatching { contentResolver.openOutputStream(uri)?.use { it.write(report.toByteArray()) } ?: error("no file") }.isSuccess
        say(if (done) "Rapport enregistré" else "Pas enregistré")
    }

    private fun share() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Rapport de plantage WuOS").putExtra(Intent.EXTRA_TEXT, report.take(MAX_SHARE))
        runCatching { startActivity(Intent.createChooser(send, "Partager le rapport")) }
    }

    private fun say(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    @Deprecated("Back: Android's home, the safe way out")
    override fun onBackPressed() = androidHome()

    companion object {
        private const val EXTRA = "report"
        private const val SAVE = 1
        private const val MAX_SHARE = 90_000
        private val BG = Color.rgb(0x0D, 0x11, 0x17)
        private val CARD = Color.rgb(0x1B, 0x24, 0x30)
        private val TEAL = Color.rgb(0x2F, 0xD4, 0xB4)
        private val ON_TEAL = Color.rgb(0x06, 0x21, 0x1C)
        private val MUTED = Color.rgb(0xB8, 0xC2, 0xCC)

        private fun file(context: Context) = File(context.filesDir, "last_crash.txt")
        /** Which process crashed, and when: « pid<TAB>ms », to pick its logs. */
        private fun meta(context: Context) = File(context.filesDir, "last_crash.meta")

        /** What happened, readable: when, which WuOS, which phone, where, and the error. */
        fun text(at: Date, build: Int, android: String, phone: String, process: String, thread: String, trace: String): String =
            "Plantage de WuOS\n" +
                "Quand : " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE).format(at) + "\n" +
                "WuOS : build $build\n" +
                "Android : $android\n" +
                "Téléphone : $phone\n" +
                "Processus : $process, fil « $thread »\n\n" +
                trace

        /** The report kept in a file (read by this screen, opened later from the « WuOS a planté » notification). */
        fun save(context: Context, process: String, thread: Thread, error: Throwable): String {
            val report = text(
                Date(), BuildConfig.BUILD_NUMBER, "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                "${Build.MANUFACTURER} ${Build.MODEL}", process, thread.name, CrashJournal.trim(android.util.Log.getStackTraceString(error)),
            )
            runCatching { file(context).writeText(report) }
            runCatching { meta(context).writeText("${android.os.Process.myPid()}\t${System.currentTimeMillis()}") }
            return report
        }

        /**
         * From WuOS's crash handler: the report kept in a file (and in the
         * intent), this screen started. False if Android refused it: then
         * Android's own handling goes on.
         */
        fun show(context: Context, process: String, thread: Thread, error: Throwable): Boolean = runCatching {
            val report = save(context, process, thread, error)
            context.startActivity(
                Intent(context, CrashActivity::class.java).putExtra(EXTRA, report.take(MAX_SHARE))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }.isSuccess
    }
}
