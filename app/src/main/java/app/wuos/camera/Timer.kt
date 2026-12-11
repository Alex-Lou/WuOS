package app.wuos.camera

/** The self-timer: off, 3 or 10 seconds; one touch goes to the next. */
enum class Delay(val seconds: Int, val label: String) {
    OFF(0, "Non"), S3(3, "3 s"), S10(10, "10 s");

    fun next(): Delay = entries[(ordinal + 1) % entries.size]

    companion object {
        fun of(name: String?): Delay = entries.firstOrNull { it.name == name } ?: OFF
    }
}

/**
 * A countdown in progress: [left] seconds before the photo. Pure (tested): the
 * screen ticks it once a second and shoots when it is [done].
 */
data class Countdown(val left: Int) {
    val done get() = left <= 0
    fun tick() = Countdown((left - 1).coerceAtLeast(0))

    companion object {
        /** The numbers shown, from [delay] down to 1 (none when off). */
        fun steps(delay: Delay): List<Int> = (delay.seconds downTo 1).toList()
    }
}
