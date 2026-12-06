package app.wuos.update

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionTest {
    @Test fun theVersionShownAndTheBuildCompared() {
        assertEquals("1.2.5", UpdateCheck.versionOfTag("v1.2.5-build.241"))
        assertEquals(241, UpdateCheck.buildOfTag("v1.2.5-build.241"))
        // The old tags still read.
        assertEquals("0.1.236", UpdateCheck.versionOfTag("v0.1.236-build.236"))
        assertEquals(236, UpdateCheck.buildOfTag("v0.1.236-build.236"))
    }
}
