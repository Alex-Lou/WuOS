package app.wuos.remote

/**
 * The keys a gamepad button can press, named as printed on a French
 * (AZERTY) keyboard but kept as their place on the keyboard (scan code,
 * set 1): the game reads the place, whatever the PC's layout. So « Z » is
 * the key where a QWERTY keyboard has W (0x11), which is what « avancer »
 * means in a game. « extended » marks the keys Windows sends with E0
 * (arrows, right Ctrl, Alt Gr…): same scan code as another key, another key.
 * Without Android: tested on its own (GameKeysTest).
 */
data class KeyChoice(val label: String, val scan: Int, val extended: Boolean = false) {
    val action get() = PadAction.key(scan, extended)
}

object GameKeys {
    /** A row of keys, one letter each, from the scan code of the first. */
    private fun row(letters: String, first: Int) = letters.mapIndexed { i, c -> KeyChoice(c.toString(), first + i) }

    val letters = row("AZERTYUIOP", 0x10) + row("QSDFGHJKLM", 0x1E) + row("WXCVBN", 0x2C)

    /** The digits row (on AZERTY, the digits come with Maj: the key is the same). */
    val digits = row("1234567890", 0x02)

    val functions = (1..12).map { n -> KeyChoice("F$n", if (n <= 10) 0x3A + n else 0x57 + n - 11) }

    val modifiers = listOf(
        KeyChoice("Maj gauche", 0x2A), KeyChoice("Maj droite", 0x36),
        KeyChoice("Ctrl gauche", 0x1D), KeyChoice("Ctrl droite", 0x1D, extended = true),
        KeyChoice("Alt", 0x38), KeyChoice("Alt Gr", 0x38, extended = true),
    )

    val specials = listOf(
        KeyChoice("Espace", 0x39), KeyChoice("Tab", 0x0F), KeyChoice("Échap", 0x01), KeyChoice("Entrée", 0x1C),
        KeyChoice("Retour arrière", 0x0E), KeyChoice("Verr. Maj", 0x3A), KeyChoice("²", 0x29),
    )

    val arrows = listOf(
        KeyChoice("↑", 0x48, extended = true), KeyChoice("←", 0x4B, extended = true),
        KeyChoice("↓", 0x50, extended = true), KeyChoice("→", 0x4D, extended = true),
    )

    val navigation = listOf(
        KeyChoice("Inser", 0x52, extended = true), KeyChoice("Suppr", 0x53, extended = true),
        KeyChoice("Début", 0x47, extended = true), KeyChoice("Fin", 0x4F, extended = true),
        KeyChoice("Page ↑", 0x49, extended = true), KeyChoice("Page ↓", 0x51, extended = true),
    )

    /** The picker's groups, in its order. */
    val groups = listOf(
        "Lettres" to letters, "Chiffres" to digits, "Espace, Échap…" to specials, "Maj, Ctrl, Alt" to modifiers,
        "Flèches" to arrows, "F1 à F12" to functions, "Inser, Suppr…" to navigation,
    )

    val all = groups.flatMap { it.second }

    /** The key with this name (« Z », « Ctrl droite »…), or null. */
    fun named(label: String): KeyChoice? = all.firstOrNull { it.label == label }

    /** The name of the key at [scan] (« Touche 5C » for one not in the list). */
    fun label(scan: Int, extended: Boolean): String =
        all.firstOrNull { it.scan == scan && it.extended == extended }?.label ?: "Touche %02X".format(scan)
}
