package app.wuos.phone

/**
 * Is this the same number? Android keeps a blocked number as it was typed
 * (« +33 6 12 34 56 78 »), the call log or a contact may say « 06 12 34 56 78 »:
 * both are written the international way (+33612345678) before comparing,
 * with the country of the SIM for a number written the national way. Without
 * Android: tested on its own (BlockMatchTest).
 */
object BlockMatch {
    /** The calling code of a country (ISO code of the SIM or network, « fr »), for the national numbers. */
    private val codes = mapOf(
        "fr" to "33", "be" to "32", "ch" to "41", "lu" to "352", "us" to "1", "ca" to "1", "gb" to "44", "es" to "34",
        "it" to "39", "de" to "49", "pt" to "351", "ma" to "212", "dz" to "213", "tn" to "216", "re" to "262",
        "gp" to "590", "mq" to "596", "gf" to "594", "yt" to "262", "mc" to "377", "nl" to "31", "at" to "43",
        "ie" to "353", "pl" to "48", "ro" to "40", "sn" to "221", "ci" to "225", "cm" to "237",
    )

    /** Countries whose numbers keep their 0 after the calling code (Italy: +39 06…). */
    private val keepsZero = setOf("39")

    /** Digits compared at the end when one of the two numbers has no country (as Android does, a bit more strictly). */
    private const val TAIL = 9

    fun callingCode(iso: String?): String? = iso?.trim()?.lowercase()?.let { codes[it] }

    /**
     * « +33612345678 » for « +33 6 12 34 56 78 », « 0033 6… » or « 06 12 34 56 78 »
     * (with [callingCode] 33); only the digits when the country is not known.
     */
    fun normalize(raw: String, callingCode: String?): String {
        val start = raw.trim().trimStart('(', ' ')
        val digits = raw.filter { it in '0'..'9' }
        return when {
            digits.isEmpty() -> ""
            start.startsWith("+") -> "+$digits"
            digits.startsWith("00") && digits.length > 4 -> "+" + digits.drop(2)
            digits.startsWith("0") && digits.length >= 8 && callingCode != null ->
                "+" + callingCode + if (callingCode in keepsZero) digits else digits.drop(1)
            else -> digits
        }
    }

    /**
     * The same number? Two international numbers: exactly. Otherwise (a country
     * not known): their last nine digits, when both have that many; a short
     * number (3631, 112) only exactly.
     */
    fun same(a: String, b: String, callingCode: String?): Boolean {
        val na = normalize(a, callingCode)
        val nb = normalize(b, callingCode)
        if (na.isEmpty() || nb.isEmpty()) return false
        if (na == nb) return true
        if (na.startsWith("+") && nb.startsWith("+")) return false
        val da = na.trimStart('+')
        val db = nb.trimStart('+')
        return da.length >= TAIL && db.length >= TAIL && da.takeLast(TAIL) == db.takeLast(TAIL)
    }
}

/** What the sheet of a number knows of it: blocked, not blocked, or not known (WuOS is not the phone app). */
enum class BlockState { BLOCKED, FREE, UNKNOWN }

/** What the « Bloquer » button of a sheet says, and what is said once touched. Without Android: tested (BlockMatchTest). */
object BlockSheet {
    /** [blocked] null: Android does not tell WuOS (it is not the phone app). */
    fun state(blocked: Boolean?): BlockState = when (blocked) {
        true -> BlockState.BLOCKED
        false -> BlockState.FREE
        null -> BlockState.UNKNOWN
    }

    /** The button: [long] in a menu (« Bloquer ce numéro »), short on a sheet. Null state: still reading. */
    fun label(state: BlockState?, long: Boolean = false): String = when (state) {
        BlockState.BLOCKED -> if (long) "Débloquer ce numéro" else "Débloquer"
        BlockState.FREE -> if (long) "Bloquer ce numéro" else "Bloquer"
        BlockState.UNKNOWN -> "Numéros bloqués d'Android"
        null -> "…"
    }

    /** What touching the button does from [state]: block or unblock in WuOS, or open Android's list. */
    enum class Action { BLOCK, UNBLOCK, OPEN_ANDROID }

    fun action(state: BlockState): Action = when (state) {
        BlockState.FREE -> Action.BLOCK
        BlockState.BLOCKED -> Action.UNBLOCK
        BlockState.UNKNOWN -> Action.OPEN_ANDROID
    }

    /**
     * What is said once done: [done] what Android answered, [after] the state
     * read again (the truth: a number still blocked is said so).
     */
    fun said(action: Action, done: Boolean, after: BlockState): String = when (action) {
        Action.BLOCK -> when {
            after == BlockState.BLOCKED || (done && after == BlockState.UNKNOWN) -> "Numéro bloqué"
            else -> "Impossible : Android n'a pas bloqué ce numéro"
        }
        Action.UNBLOCK -> when {
            after == BlockState.FREE || (done && after == BlockState.UNKNOWN) -> "Numéro débloqué"
            done -> "Impossible : ce numéro est encore bloqué. Voir « Numéros bloqués »"
            else -> "Impossible : ce numéro n'a pas été trouvé dans les numéros bloqués"
        }
        Action.OPEN_ANDROID ->
            if (done) "Liste d'Android : ajoute ou retire ce numéro"
            else "Impossible d'ouvrir la liste d'Android : numéro copié"
    }
}
