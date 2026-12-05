package app.wuos.mail

/**
 * Which unread mails are news, without Android (MailNewsTest): those not yet
 * announced nor seen in WuMail's list. The very first look only learns what
 * is there (no flood of old mails). [known] stays bounded.
 */
object MailNews {
    const val KEEP = 300

    data class Result(val fresh: List<MailLine>, val known: List<String>)

    /** [unread]: newest first. [known]: ids already announced or seen, newest first; null on the very first look. */
    fun sort(unread: List<MailLine>, known: List<String>?): Result {
        if (known == null) return Result(emptyList(), unread.map { it.id }.take(KEEP))
        val seen = known.toHashSet()
        val fresh = unread.filter { it.id !in seen }
        return Result(fresh, (fresh.map { it.id } + known).take(KEEP))
    }

    /** [ids] seen in WuMail's list: added to [known] (no notification for them later). */
    fun learn(known: List<String>?, ids: List<String>): List<String> {
        val old = known.orEmpty()
        val seen = old.toHashSet()
        return (ids.filter { it !in seen } + old).take(KEEP)
    }
}
