package app.wuos.passwords

/** A login in clear, only in memory: from Google's CSV, a backup, or the editor. */
@kotlinx.serialization.Serializable
data class Plain(
    val title: String,
    val site: String = "",
    val app: String = "",
    val username: String = "",
    val password: String = "",
    val note: String = "",
)

/**
 * Google's export (passwords.google.com › Exporter, or Chrome): a CSV whose
 * first line names the columns (name, url, username, password, note).
 * Read in memory only; WuOS never keeps the file.
 */
object Csv {
    /** RFC 4180: commas, quotes doubled inside quotes, line breaks inside quotes. */
    fun rows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        val s = text.removePrefix(Char(0xFEFF).toString())
        while (i < s.length) {
            val c = s[i]
            when {
                quoted && c == '"' && i + 1 < s.length && s[i + 1] == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> { row.add(cell.toString()); cell.clear() }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < s.length && s[i + 1] == '\n') i++
                    row.add(cell.toString()); cell.clear()
                    if (row.any { it.isNotEmpty() }) rows.add(row)
                    row = mutableListOf()
                }
                else -> cell.append(c)
            }
            i++
        }
        row.add(cell.toString())
        if (row.any { it.isNotEmpty() }) rows.add(row)
        return rows
    }

    /** The logins of Google's CSV; null when it isn't one (no « password » column). */
    fun google(text: String): List<Plain>? {
        val all = rows(text)
        val head = all.firstOrNull()?.map { it.trim().lowercase() } ?: return null
        val pw = head.indexOf("password").takeIf { it >= 0 } ?: return null
        fun col(row: List<String>, name: String) = head.indexOf(name).let { if (it >= 0) row.getOrNull(it).orEmpty().trim() else "" }
        return all.drop(1).mapNotNull { row ->
            val password = row.getOrNull(pw).orEmpty()
            if (password.isEmpty()) return@mapNotNull null
            val url = col(row, "url")
            val app = Sites.appOf(url)
            val site = if (app.isEmpty()) Sites.host(url) else ""
            Plain(
                title = col(row, "name").ifEmpty { site.ifEmpty { app } },
                site = site, app = app,
                username = col(row, "username"), password = password, note = col(row, "note"),
            )
        }
    }
}
