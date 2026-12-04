package app.wuos.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryRequestTest {
    @Test fun theDevicesViewOfTheServerIsRead() {
        val json = """{"manager":true,"devices":[{"id":1,"name":"WuOS"}],"requests":[{"id":7,"account":"Anya","mine":false,
            "label":"Chrome sur Android","ip":"203.0.113.7","createdAt":"2026-12-04T18:00:00Z","expiresAt":"2026-12-04T18:10:00Z",
            "choices":[],"reason":null,"needsCode":false,"passwordOk":true,"location":"Lyon, France","newDevice":true,"check":null}]}"""
        val v = SecurityJson.decodeFromString(DevicesView.serializer(), json)
        val r = v.requests.single()
        assertEquals(7L, r.id)
        assertEquals("Anya", r.account)
        assertTrue(r.passwordOk && r.newDevice)
        assertNull(r.reason)
        assertEquals("Lyon, France", r.location)
    }
}
