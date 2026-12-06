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

    /** The logins of Google's CSV (or any other this reads, see [logins]); null when it isn't one. */
    fun google(text: String): List<Plain>? = logins(text)

    // The column names each manager writes (Google/Chrome, Firefox, Bitwarden, Proton Pass, LastPass, KeePass, Dashlane…).
    private val titleCols = listOf("name", "title", "account", "nom")
    private val urlCols = listOf("url", "login_uri", "website", "web site", "uri", "hostname", "origin_url", "site")
    private val userCols = listOf("username", "login_username", "login name", "login", "user", "email", "identifiant", "user name")
    private val passCols = listOf("password", "login_password", "pass", "mot de passe")
    private val noteCols = listOf("note", "notes", "comments", "extra", "comment")

    /**
     * The logins of an exported CSV, whichever manager wrote it; null when the
     * file has no password column. Rows without a password, and rows that are
     * not logins (Bitwarden's cards and notes), are left out; the same login
     * twice in the file is kept once.
     */
    fun logins(text: String): List<Plain>? {
        val all = rows(text)
        val head = all.firstOrNull()?.map { it.trim().lowercase() } ?: return null
        fun find(names: List<String>) = names.firstNotNullOfOrNull { n -> head.indexOf(n).takeIf { it >= 0 } }
        val pw = find(passCols) ?: return null
        val title = find(titleCols); val url = find(urlCols); val user = find(userCols); val note = find(noteCols)
        val type = head.indexOf("type").takeIf { it >= 0 }
        fun cell(row: List<String>, i: Int?) = if (i == null) "" else row.getOrNull(i).orEmpty().trim()
        val seen = HashSet<List<String>>()
        return all.drop(1).mapNotNull { row ->
            val password = row.getOrNull(pw).orEmpty()
            if (password.isEmpty()) return@mapNotNull null
            if (type != null && cell(row, type).let { it.isNotEmpty() && !it.equals("login", true) }) return@mapNotNull null
            val link = cell(row, url)
            val app = Sites.appOf(link)
            val site = if (app.isEmpty()) Sites.host(link) else ""
            val p = Plain(
                title = cell(row, title).ifEmpty { site.ifEmpty { app } },
                site = site, app = app,
                username = cell(row, user), password = password, note = cell(row, note),
            )
            p.takeIf { seen.add(listOf(site, app, p.username.lowercase(), password)) }
        }
    }
}
