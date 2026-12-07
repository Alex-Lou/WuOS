package app.wuos.keyboard

import android.app.ActivityManager
import android.content.Context
import kotlin.math.min

/**
 * How much of the touch effects this phone can afford right now, learnt from
 * the keyboard's own frames. It sits on top of the user's « Effet au toucher »
 * and never changes it: a slow phone gets fewer, simpler particles, a fast one
 * gets the style exactly as chosen. Nothing is saved: it lives as long as the
 * keyboard's process, and starts again from [initialLevel] the next time.
 *
 * Only the frames of the existing animation loop are fed in (it runs only while
 * drops or particles move), so a still keyboard costs nothing and is not judged.
 *
 * « Son clavier » ([HerKeyboard]) can make it act as a modest phone's ([modest]).
 *
 * Pure Kotlin (no Android) so its rules are unit-tested.
 */
internal class EffectBudget(startLevel: Int = 0, modest: Boolean = false) {

    /** Where this phone itself starts ([initialLevel]): where it goes back to when [modest] is turned off. */
    private val deviceStart = startLevel.coerceIn(0, LEVELS.lastIndex)

    /**
     * Acting as a modest phone, for « Son clavier ». A fast phone cannot be made slow, and its
     * smooth frames would soon bring every particle back, which is not what she sees. So this
     * imitates what her phone would end up doing: it starts at a low-RAM phone's level
     * ([MODEST_LEVEL], under half) and never goes above it, and its jank detector is stricter
     * (a frame counts as slow sooner, fewer slow frames are enough to cut, it waits longer before
     * giving a level back), so whatever stutter his phone does show is punished as hers would be.
     */
    var modest: Boolean = modest
        private set

    /** 0 = everything the user chose … [LEVELS].lastIndex = no particles (the drop and the pressed key stay). */
    var level: Int = if (modest) MODEST_LEVEL else deviceStart
        private set

    /** The highest the budget may go: everything for a real phone, under half while acting as a modest one. */
    private val topLevel get() = if (modest) MODEST_LEVEL else 0
    private val slowRatio get() = if (modest) MODEST_SLOW_RATIO else SLOW_RATIO
    private val jankShare get() = if (modest) MODEST_JANK_SHARE else JANK_SHARE
    private val calmShare get() = if (modest) MODEST_CALM_SHARE else CALM_SHARE
    private val holdStart get() = if (modest) MODEST_HOLD_MS else HOLD_MS

    /** What the user's strength is multiplied by: 1 (as chosen) down to 0 (no particles). */
    val factor: Float get() = LEVELS[level]

    // The last ~second of animated frames, as a ring (no allocation per frame).
    private val dur = FloatArray(RING)
    private val slow = BooleanArray(RING)
    private var head = 0 // index of the oldest frame
    private var size = 0
    private var sumMs = 0f
    private var slowCount = 0

    /** Smooth animation seen since the last change (ms): the budget only goes back up after [holdMs] of it. */
    private var smoothMs = 0f
    /** How long the animation must stay smooth before one level comes back; doubled each time a raise turned out too much. */
    private var holdMs = if (modest) MODEST_HOLD_MS else HOLD_MS
    private var lastChangeWasRaise = false

    /**
     * Turns the modest phone on or off, starting afresh from its starting level: on, a low-RAM
     * phone's; off, this phone's own, as if the keyboard had just opened. Same value: nothing changes.
     */
    fun setModest(on: Boolean) {
        if (on == modest) return
        modest = on
        level = if (on) MODEST_LEVEL else deviceStart
        holdMs = holdStart
        lastChangeWasRaise = false
        smoothMs = 0f
        clearWindow()
    }

    /**
     * One frame of the animation took [durationMs], on a display that shows one every [intervalMs].
     * Called from the frame loop only; ignores nonsense values instead of failing.
     */
    fun onFrame(durationMs: Float, intervalMs: Float) {
        if (!(durationMs > 0f) || !(intervalMs > 0f)) return
        val isSlow = durationMs > slowRatio * intervalMs
        // A single long stall (the keyboard hidden, the app paused) counts as one slow frame,
        // but must not stand for a whole second of animation on its own.
        val d = min(durationMs, MAX_FRAME_MS)
        push(d, isSlow)

        // Judge only on a full second with enough frames: one hiccup is 1 frame out of ~60.
        val ready = sumMs >= WINDOW_MS && size >= MIN_FRAMES
        val slowShare = if (size == 0) 0f else slowCount.toFloat() / size

        if (ready && slowShare > jankShare) {
            if (level < LEVELS.lastIndex) {
                level++
                // We had just raised it and it janks again: wait longer before trying once more,
                // so the effects do not flicker between two levels.
                if (lastChangeWasRaise) holdMs = min(holdMs * 2, HOLD_MAX_MS)
                lastChangeWasRaise = false
            }
            // A fresh second is needed to judge the new level (the old frames were drawn with more particles).
            clearWindow()
            smoothMs = 0f
            return
        }
        // Some jank but not enough to cut further: not smooth either, so no raise.
        if (ready && slowShare > calmShare) {
            smoothMs = 0f
            return
        }
        smoothMs += d
        if (smoothMs >= holdMs && level > topLevel) {
            level--
            lastChangeWasRaise = true
            smoothMs = 0f
        }
    }

    private fun push(d: Float, isSlow: Boolean) {
        if (size == RING) drop() // only at absurd refresh rates; keeps the ring bounded
        val i = (head + size) % RING
        dur[i] = d; slow[i] = isSlow
        size++; sumMs += d
        if (isSlow) slowCount++
        // Keep just over WINDOW_MS: drop the oldest while the rest still covers a second.
        while (size > 1 && sumMs - dur[head] >= WINDOW_MS) drop()
    }

    private fun drop() {
        sumMs -= dur[head]
        if (slow[head]) slowCount--
        head = (head + 1) % RING
        size--
    }

    private fun clearWindow() { head = 0; size = 0; sumMs = 0f; slowCount = 0 }

    companion object {
        /** The levels: as chosen, about two thirds, under half, a quarter, none. */
        val LEVELS = floatArrayOf(1f, 0.7f, 0.45f, 0.25f, 0f)
        /** A frame longer than this many display intervals is a slow one (a frame missed, or nearly). */
        const val SLOW_RATIO = 1.5f
        /** The sliding window of animation judged (ms). */
        const val WINDOW_MS = 1000f
        /** At least this many frames in it before judging (a second at a very low rate is no evidence). */
        const val MIN_FRAMES = 20
        /** More slow frames than this share over the window: one level down. */
        const val JANK_SHARE = 0.2f
        /** Fewer than this share: the animation counts as smooth (towards a raise). */
        const val CALM_SHARE = 0.1f
        /** Smooth animation needed before one level comes back (ms), and its ceiling after repeated bounces. */
        const val HOLD_MS = 6000f
        const val HOLD_MAX_MS = 30000f
        /** One frame never counts for more than this (ms) of the window. */
        const val MAX_FRAME_MS = 100f
        private const val RING = 512

        /** « Son clavier »: a low-RAM phone's start (under half), and the most it ever gives back. */
        const val MODEST_LEVEL = 2
        /** « Son clavier »: a frame a quarter late already counts as slow (instead of half). */
        const val MODEST_SLOW_RATIO = 1.25f
        /** « Son clavier »: a tenth of slow frames is enough to cut a level, a twentieth stops the way back up. */
        const val MODEST_JANK_SHARE = 0.1f
        const val MODEST_CALM_SHARE = 0.05f
        /** « Son clavier »: twice as long smooth before a level comes back. */
        const val MODEST_HOLD_MS = 12000f

        /**
         * Where to start before any frame is seen. A low-RAM phone (Android Go class: weak GPU, little
         * memory) starts at « under half »; one with 4 cores or fewer (older or entry SoCs) one level down;
         * any other phone, including a recent 8-core mid-range one, starts as the user chose, since the
         * measurement corrects it within about a second of typing if needed. Starting lower everywhere
         * would hide the chosen style for no reason on phones that cope.
         */
        fun initialLevel(lowRam: Boolean, cores: Int): Int = when {
            lowRam -> 2
            cores in 1..4 -> 1
            else -> 0
        }

        private var shared: EffectBudget? = null

        /**
         * « Son clavier » turned on or off in this process (main thread): the budget already
         * made follows at once; one made later reads the saved switch itself ([of]).
         */
        fun simulateModest(on: Boolean) { shared?.setModest(on) }

        /**
         * The one budget of this process (main thread only): what was learnt while typing carries over
         * from one opening of the keyboard to the next, never to disk. Any failure reading the device
         * just means starting at full.
         */
        fun of(context: Context): EffectBudget = shared ?: run {
            val lowRam = try {
                (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
            } catch (_: Throwable) { false }
            val cores = try { Runtime.getRuntime().availableProcessors() } catch (_: Throwable) { 8 }
            // « Son clavier » on (saved, so it outlives the process): act as a modest phone from the start.
            val modest = try { HerKeyboard.load(context).on } catch (_: Throwable) { false }
            EffectBudget(initialLevel(lowRam, cores), modest).also { shared = it }
        }
    }
}
