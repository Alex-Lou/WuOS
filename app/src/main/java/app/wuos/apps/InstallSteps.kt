package app.wuos.apps

/**
 * Where one install is, seen from the screen that started it (WuOS, or the
 * card « Mise à jour de… »): 1 Android's window (its warnings, the
 * fingerprint), 2 the phone's own scan (Xiaomi: « Scanner » or « Sauter »,
 * a couple of seconds after the fingerprint), 3 Android finishing. Each
 * time another screen covers ours, then leaves, is one step done.
 */
class InstallSteps {
    enum class Step(val n: Int, val label: String) {
        CONFIRM(1, "Confirme dans Android"),
        SCAN(2, "Scan : Scanner ou Sauter"),
        INSTALL(3, "Installation…"),
    }

    var step = Step.CONFIRM
        private set

    /** How many screens have covered ours since Android's window was asked for. */
    private var covered = 0

    /** Android's window is being opened: back to step 1. */
    fun asked() {
        step = Step.CONFIRM
        covered = 0
    }

    /** Our screen in front ([front]) or covered. */
    fun focus(front: Boolean) {
        if (!front) { covered++; return }
        step = when (covered) {
            0 -> Step.CONFIRM // Android's window not shown yet
            1 -> Step.SCAN // its window closed: the scan comes next (seconds later)
            else -> Step.INSTALL // the scan closed too
        }
    }

    /** « 2/3 Scan : Scanner ou Sauter ». */
    fun text(): String = "${step.n}/3 ${step.label}"
}
