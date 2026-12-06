package app.wuos.dav

/** The small rules of the contacts sync, without Android (VCardTest). */
object Match {
    /** A number's last 9 digits (« 06 12 34 56 78 » and « +33 6 12 34 56 78 » are the same). */
    fun digits(n: String) = n.filter { it.isDigit() }.takeLast(9)

    /** A birthday as Android keeps it: « 19900314 » → « 1990-03-14 », « --0314 » → « --03-14 ». */
    fun date(s: String): String {
        val t = s.trim().substringBefore('T')
        return when {
            t.length == 8 && t.all { it.isDigit() } -> "${t.take(4)}-${t.substring(4, 6)}-${t.substring(6)}"
            t.length == 6 && t.startsWith("--") && t.drop(2).all { it.isDigit() } -> "--${t.substring(2, 4)}-${t.substring(4)}"
            else -> t
        }
    }

    private fun nameKey(c: Card) = c.name.lowercase().filter { it.isLetterOrDigit() }

    /** The same person twice: same name, and a number or a mail in common (or neither has any). */
    fun same(a: Card, b: Card): Boolean {
        if (nameKey(a).isEmpty() || nameKey(a) != nameKey(b)) return false
        val pa = a.phones.map { digits(it.value) }.filter { it.isNotEmpty() }.toSet()
        val pb = b.phones.map { digits(it.value) }.filter { it.isNotEmpty() }.toSet()
        val ea = a.emails.map { it.value.lowercase() }.toSet()
        val eb = b.emails.map { it.value.lowercase() }.toSet()
        if (pa.isEmpty() && pb.isEmpty() && ea.isEmpty() && eb.isEmpty()) return true
        return pa.any { it in pb } || ea.any { it in eb }
    }

    /** [a] with the numbers and mails of [b] it misses. */
    fun merged(a: Card, b: Card) = a.copy(
        phones = a.phones + b.phones.filter { p -> a.phones.none { digits(it.value) == digits(p.value) } },
        emails = a.emails + b.emails.filter { e -> a.emails.none { it.value.equals(e.value, ignoreCase = true) } },
        org = a.org.ifBlank { b.org }, note = a.note.ifBlank { b.note }, birthday = a.birthday.ifBlank { b.birthday },
    )

    /** An href as one path, whatever its spelling (« %40 » or « @ »). */
    fun path(href: String): String {
        val p = href.substringAfter("://").let { if (href.contains("://")) "/" + it.substringAfter('/') else it }
        return runCatching { java.net.URLDecoder.decode(p.replace("+", "%2B"), "UTF-8") }.getOrDefault(p).trimEnd('/')
    }

    /** A raw contact as the plan sees it. */
    data class Local(val id: Long, val href: String?, val etag: String?, val dirty: Boolean, val deleted: Boolean)

    /** What one sync does. */
    data class Plan(
        val deleteOnServer: List<Local>,
        val purge: List<Long>,
        val send: List<Long>,
        val fetch: List<String>,
        /** Local raw contact id → href, changed on the server and not here. */
        val refresh: Map<Long, String>,
        val goneFromServer: List<Long>,
    )

    /**
     * The plan, from the phone's raw contacts and the server's list (href → etag).
     * A card changed on both sides: the phone's goes up (the last change made by hand).
     * The server's list empty while the phone has some synced already: nothing is
     * deleted here (a wrong or emptied address book must not wipe the phone).
     */
    fun plan(local: List<Local>, remote: Map<String, String>): Plan {
        val server = remote.entries.associate { path(it.key) to it }
        val known = local.mapNotNull { it.href?.let(::path) }.toSet()
        val deleted = local.filter { it.deleted }
        val alive = local.filter { !it.deleted }
        val synced = alive.count { it.href != null }
        val wipeGuard = remote.isEmpty() && synced > 5
        return Plan(
            deleteOnServer = deleted.filter { it.href != null && path(it.href) in server },
            purge = deleted.filter { it.href == null || path(it.href) !in server }.map { it.id },
            send = alive.filter { it.dirty || it.href == null }.map { it.id },
            fetch = server.filterKeys { it !in known }.values.map { it.key },
            refresh = alive.filter { !it.dirty && it.href != null }.mapNotNull { l ->
                val s = server[path(l.href!!)] ?: return@mapNotNull null
                if (s.value != l.etag) l.id to s.key else null
            }.toMap(),
            goneFromServer = if (wipeGuard) emptyList() else alive.filter { !it.dirty && it.href != null && path(it.href) !in server }.map { it.id },
        )
    }
}
