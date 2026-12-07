package app.wuos.system

/**
 * Who holds something kept on only while one of WuOS's windows is in front
 * (the [Watchdog], the mail's live link): the home ([app.wuos.MainActivity])
 * and each of WuOS's own apps in its window ([app.wuos.OwnAppActivity]) take it
 * when they come in front, and only the one holding it can let it go. Going from
 * one window to the other, Android may bring the new one in front before it
 * puts the old one away: the old one's « gone » must not stop what the new one
 * just took. Pure rule, tested.
 */
class OnScreen {
    private var holder: String? = null

    /** [who] comes in front: it holds it now (started if it was not on, else it just changes hands). */
    @Synchronized
    fun take(who: String) {
        holder = who
    }

    /** [who] leaves the screen: true if it held it (stop it); false if another window took it since. */
    @Synchronized
    fun leave(who: String): Boolean {
        if (holder != who) return false
        holder = null
        return true
    }
}
