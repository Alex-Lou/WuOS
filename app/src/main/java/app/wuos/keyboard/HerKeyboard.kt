package app.wuos.keyboard

import android.content.Context
import app.wuos.home.JsonStore
import kotlinx.serialization.Serializable

/**
 * « Son clavier »: one touch makes the owner's keyboard type the way his
 * wife's does on her mid-range Motorola (Patounes, effects « Fort », a phone
 * that cannot afford every particle), so he can try a change as she will feel
 * it before telling her. Touched again, his own keyboard comes back exactly.
 *
 * His own choice waits meanwhile in a small file of its own (son_clavier.json),
 * apart from keyboard.json: whatever he tries while « Son clavier » is on never
 * overwrites it. The on/off state is in the same file, so it survives the
 * keyboard's process being killed and the phone restarting.
 *
 * Only offered in WuOS ([offered]): WuPad is the keyboard she installs, it has
 * no one else's keyboard to imitate.
 */
@Serializable
data class HerKeyboard(
    val on: Boolean = false,
    /** His own choice, as it was when « Son clavier » was turned on (null while off). */
    val mine: KeyboardChoice? = null,
) {
    companion object {
        /** The look of her keyboard: the style she uses, at its strongest effects. */
        val HER_STYLE = KeyboardStyle.PAWS
        val HER_PARTICLES = Particles.STRONG

        /** WuOS only, told apart from WuPad by the app's package (both build the same keyboard files). */
        fun offered(context: Context): Boolean = context.packageName == "app.wuos"

        /**
         * Turning it on: his [current] choice kept aside, and hers to wear. Her colours are the
         * defaults (the style's, in the theme's hue), since his own colours would not be what she sees.
         * Her vibration is not known: his stays as it is. Already on: nothing changes, so a second
         * touch can never save her look over his.
         */
        fun turnOn(state: HerKeyboard, current: KeyboardChoice): Pair<HerKeyboard, KeyboardChoice> {
            if (state.on) return state to current
            val hers = current.copy(
                style = HER_STYLE, particles = HER_PARTICLES,
                colours = ColourMode.THEME, own = OwnColours(), custom = null, themed = null,
            )
            return HerKeyboard(on = true, mine = current) to hers
        }

        /**
         * Turning it off: his kept choice exactly as it was. Nothing kept (an unreadable file):
         * the keyboard stays as it is rather than inventing a choice he never made.
         */
        fun turnOff(state: HerKeyboard, current: KeyboardChoice): Pair<HerKeyboard, KeyboardChoice> =
            HerKeyboard() to (state.mine ?: current)

        private fun store(context: Context) = JsonStore(context, "son_clavier.json", serializer())

        /** Off when never set, unreadable, or in WuPad. */
        fun load(context: Context): HerKeyboard =
            if (!offered(context)) HerKeyboard() else runCatching { store(context).load() }.getOrNull() ?: HerKeyboard()

        /**
         * One touch of the switch, from the keyboard or from Personnaliser: saves both files and
         * tells this process's [EffectBudget]; the keyboard's own process (apart from WuOS's) catches
         * up the next time it opens (WuKeyboard.readLook). Returns the choice now worn, or null if
         * nothing could be written (the switch then stays as it was).
         */
        fun set(context: Context, on: Boolean): KeyboardChoice? = runCatching {
            val state = load(context)
            val current = KeyboardChoice.load(context)
            val (next, choice) = if (on) turnOn(state, current) else turnOff(state, current)
            // In the order that never loses his choice if the second write fails: turning on, his choice
            // is put aside before hers replaces it; turning off, his is back in keyboard.json before
            // the copy aside is cleared.
            if (on) { store(context).save(next); KeyboardChoice.save(context, choice) }
            else { KeyboardChoice.save(context, choice); store(context).save(next) }
            EffectBudget.simulateModest(next.on)
            choice
        }.getOrNull()
    }
}
