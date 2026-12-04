package app.wuos.security

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class MazeTest {
    private val gates = listOf("sentinel", "tunnel", "limit", "trap", "ban")
    private fun e(result: String, door: String? = null, kind: String = "", at: String = "2026-12-04T10:00:00Z") =
        Event(id = 1, at = at, kind = kind, result = result, door = door)

    @Test fun anAttemptStopsAtItsDoor() {
        assertEquals(3, Maze.stopOf(e("blocked", door = "trap"), gates))
        assertEquals(0, Maze.stopOf(e("blocked", door = "sentinel"), gates))
    }

    @Test fun aSignInThatWorkedGetsIn() {
        assertEquals(Maze.IN, Maze.stopOf(e("success", door = "app"), gates))
    }

    @Test fun withoutAKnownDoorTheKindHints() {
        assertEquals(4, Maze.stopOf(e("blocked", kind = "IP_BANNED"), gates))
        assertEquals(0, Maze.stopOf(e("blocked", kind = "IP_BANNED"), listOf("sentinel", "tunnel")))
    }

    @Test fun aRefusedSignInStopsAtTheLastDoor() {
        // "web" is how it came, not a door of the list: the sign-in itself refused it.
        assertEquals(gates.size, Maze.stopOf(e("refused", door = "web", kind = "LOGIN_FAILED"), gates))
        assertEquals(0, Maze.stopOf(e("refused"), emptyList()))
    }

    @Test fun onlyTheLast24HoursAreDrawn() {
        val now = Instant.parse("2026-12-04T12:00:00Z")
        val list = listOf(e("refused", at = "2026-12-04T11:00:00Z"), e("refused", at = "2026-12-02T11:00:00Z"), e("refused", at = "oops"))
        assertEquals(1, Maze.recent(list, now).size)
    }
}
