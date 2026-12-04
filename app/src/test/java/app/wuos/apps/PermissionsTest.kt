package app.wuos.apps

import org.junit.Assert.assertEquals
import org.junit.Test

class PermissionsTest {
    private val a = "android.permission."

    @Test fun groupedInPlainWordsGivenFirst() {
        val groups = Permissions.of(
            listOf("${a}INTERNET", "${a}ACCESS_COARSE_LOCATION", "${a}ACCESS_FINE_LOCATION", "${a}CAMERA", "${a}RECORD_AUDIO", "${a}VIBRATE"),
            listOf(true, false, true, false, true, true),
        )
        assertEquals(
            listOf(Permissions.Group("Micro", true), Permissions.Group("Position", true), Permissions.Group("Caméra", false)),
            groups,
        )
    }

    @Test fun nothingToSayForAnAppWithoutAsking() {
        assertEquals(emptyList<Permissions.Group>(), Permissions.of(listOf("${a}INTERNET"), listOf(true)))
    }
}
