package app.wuos.security

import app.wuos.security.Maze.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class MazeTest {
    private fun e(kind: String, result: String = "refused", door: String? = null, account: String? = null, device: String? = null, detail: String? = null, at: String = "2026-12-04T10:00:00Z") =
        Event(id = 1, at = at, kind = kind, result = result, door = door, account = account, device = device, detail = detail)

    @Test fun onlyThreeKindsReachTheHeart() {
        for (k in listOf("LOGIN_OK", "DEVICE_APPROVED", "DEVICE_ADOPTED")) assertEquals(k, Spot.HEART, Maze.stopOf(e(k, "success"))!!.spot)
    }

    @Test fun ourOwnActionsStopAtTheirDoorAskingWasItYou() {
        assertEquals(Maze.Stop(Spot.TOKEN, Maze.AGAIN), Maze.stopOf(e("PASSWORD_CHANGED", "success", door = "token")))
        assertEquals(Maze.Stop(Spot.TOKEN, Maze.AGAIN), Maze.stopOf(e("LOGOUT_ALL", "success")))
        assertEquals(Maze.Stop(Spot.DEVICE, Maze.AGAIN), Maze.stopOf(e("DEVICE_REMOVED", "success")))
    }

    @Test fun theTableOfSection7() {
        assertEquals(Maze.Stop(Spot.DEVICE, Maze.WAIT), Maze.stopOf(e("DEVICE_PENDING")))
        assertEquals(Maze.Stop(Spot.DEVICE, Maze.CROSS), Maze.stopOf(e("DEVICE_REFUSED")))
        assertEquals(Maze.Stop(Spot.SAND, Maze.SAND_MARK), Maze.stopOf(e("IP_BANNED", "blocked")))
        assertEquals(Maze.Stop(Spot.LOCK, Maze.LOCK_MARK), Maze.stopOf(e("LOCKED", "blocked")))
        for (k in listOf("LOGIN_FAILED", "UNKNOWN_USER", "PASSWORD_CHANGE_FAILED")) assertEquals(Maze.Stop(Spot.PASSWORD, Maze.CROSS), Maze.stopOf(e(k)))
        assertEquals(Spot.TRAP_LEFT, Maze.stopOf(e("TRAP", "blocked", detail = "/wp-login.php"))!!.spot)
        assertEquals(Spot.TRAP_RIGHT, Maze.stopOf(e("TRAP", "blocked", detail = "/phpmyadmin"))!!.spot)
    }

    @Test fun theDoorOnlyPlacesAnUnknownKind() {
        // A known kind ignores its door.
        assertEquals(Spot.PASSWORD, Maze.stopOf(e("LOGIN_FAILED", door = "tunnel"))!!.spot)
        val odd = Maze.stopOf(e("SOMETHING_NEW", "success", door = "lock"))!!
        assertEquals(Spot.LOCK, odd.spot)
        assertTrue(odd.neutral)
        assertNull(Maze.stopOf(e("SOMETHING_NEW", door = "web")))
    }

    @Test fun theDotsColour() {
        assertEquals(Maze.Who.US, Maze.whoOf(e("LOGIN_OK", account = "Compte 1", device = "Robot ?")))
        assertEquals(Maze.Who.ROBOT, Maze.whoOf(e("TRAP", device = "Robot · curl")))
        assertEquals(Maze.Who.UNKNOWN, Maze.whoOf(e("LOGIN_FAILED", device = "Firefox")))
    }

    @Test fun onlyTheLast24HoursAreDrawn() {
        val now = Instant.parse("2026-12-04T12:00:00Z")
        val list = listOf(e("LOGIN_FAILED", at = "2026-12-04T11:00:00Z"), e("LOGIN_FAILED", at = "2026-12-02T11:00:00Z"), e("LOGIN_FAILED", at = "oops"))
        assertEquals(1, Maze.recent(list, now).size)
    }

    @Test fun plainWords() {
        val s = Maze.sentence(e("TRAP", detail = "/.env")).joinToString("") { it.text }
        assertEquals("🤖 Un robot a ouvert la fausse porte /.env → piégé, banni 7 jours", s)
    }
}
