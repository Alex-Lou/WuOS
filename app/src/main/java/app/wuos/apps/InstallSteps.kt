package app.wuos.apps

/**
 * Where one install is, seen from the screen that started it (WuOS, or the
 * card « Mise à jour de… »). On a Xiaomi: 1 Android's window (« Installer »),
 * 2 the warning answered with the fingerprint, 3 the phone's scan
 * (« Scanner » or « Sauter », a couple of seconds after the fingerprint,
 * often once Android has already said yes), 4 done. Each screen that covers
 * ours then leaves is one step on; Android's yes means the scan may come
 * next. Never goes back. What was seen, and when, is kept for the journal.
 */
class InstallSteps(private val clock: () -> Long = System::currentTimeMillis) {
    enum class Step(val n: Int, val label: String) {
        CONFIRM(1, "Touche « Installer »"),
        PRINT(2, "Ton empreinte, puis « Sauter »"),
        SCAN(3, "Scan : touche « Sauter »"),
        INSTALL(4, "Installation…"),
    }

    var step = Step.CONFIRM
        private set

    /** How many screens have covered ours since Android's window was asked for. */
    private var covered = 0
    private var start = 0L
    private val seen = StringBuilder()

    /** Android's window is being opened: back to step 1. */
    fun asked() {
        step = Step.CONFIRM
        covered = 0
        start = clock()
        seen.clear()
        note("fenêtre demandée")
    }

    /** Our screen in front ([front]) or covered. */
    fun focus(front: Boolean) {
        if (!front) {
            covered++
            note("couvert ($covered)")
            return
        }
        note("devant")
        on(
            when (covered) {
                0 -> Step.CONFIRM // Android's window not shown yet
                1 -> Step.PRINT // its window closed: the fingerprint's warning, then the scan
                2 -> Step.SCAN // the warning closed: the scan comes (seconds later)
                else -> Step.INSTALL
            },
        )
    }

    /** Android said yes: the phone's scan (« Sauter ») may still come. */
    fun installed() {
        note("Android : oui")
        on(Step.SCAN)
    }

    /** All done: no screen came over ours for a while after the yes. */
    fun finished() {
        note("fini")
        on(Step.INSTALL)
    }

    private fun on(s: Step) { if (s.ordinal > step.ordinal) step = s }

    private fun note(what: String) {
        if (seen.length > 600) return
        if (seen.isNotEmpty()) seen.append(" · ")
        seen.append("${(clock() - start) / 100 / 10.0} s ").append(what)
    }

    /** « 3/4 Scan : touche « Sauter » ». */
    fun text(): String = "${step.n}/4 ${step.label}"

    /** What was seen, with the seconds since the window was asked for (for WuOS's journal). */
    fun timeline(): String = seen.toString()
}
