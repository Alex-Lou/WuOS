package app.wuos.control

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * The emergency control file's rules, on the vectors shared with CI's checker
 * (.github/scripts/control_vectors.json, also read by control_validate_test.py),
 * so the phones, CI and the PC agree byte for byte.
 */
class ControlTest {
    private val vectors: JsonObject by lazy {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null && !File(dir, ".github/scripts/control_vectors.json").exists()) dir = dir.parentFile
        Json.parseToJsonElement(File(dir ?: error("control_vectors.json not found"), ".github/scripts/control_vectors.json").readText()).jsonObject
    }

    private fun key(role: String) = vectors["keys"]!!.jsonObject[role]!!.jsonObject
    private fun k(role: String, field: String) = key(role)[field]!!.jsonPrimitive.content
    private fun docText(name: String) = vectors["docs"]!!.jsonObject[name]!!.jsonPrimitive.content
    private fun doc(name: String) = Control.read(docText(name))
    private fun raw(role: String) = PaperKey.read(k(role, "code"))!!
    private fun owner(role: String) = Control.Owner(k(role, "id"), role, k(role, "pub"))

    /** [json] signed by the vectors' keys of [roles] (old signatures dropped). */
    private fun signed(json: JsonObject, vararg roles: String): Control.Doc {
        val data = Control.signedBytes(json)
        val sigs = roles.map { role ->
            JsonObject(mapOf("by" to JsonPrimitive(k(role, "id")), "sig" to JsonPrimitive(Keys.sign(PaperKey.privateKey(raw(role)), data))))
        }
        return Control.shape(JsonObject(json + ("sig" to JsonArray(sigs))))
    }

    private fun refused(block: () -> Unit) {
        try { block(); fail("should be refused") } catch (e: Control.Refused) { }
    }

    // ---------------------------------------------------------------- the paper key

    @Test fun paperCodeToPublicKeyVectors() {
        for (role in listOf("paper", "phone", "pc")) {
            val bytes = raw(role)
            assertEquals(role, k(role, "raw_hex"), bytes.joinToString("") { "%02x".format(it) })
            assertEquals(role, k(role, "code"), PaperKey.show(bytes))
            assertEquals(role, k(role, "d_hex"), PaperKey.scalar(bytes).toString(16).padStart(64, '0'))
            assertEquals(role, k(role, "pub"), PaperKey.publicB64(bytes))
            assertEquals(role, k(role, "id"), Keys.ownerId(role, k(role, "pub")))
        }
    }

    /** The PC side's own cross-check (Rust): the same code gives the same key. */
    @Test fun paperVectorFromThePc() {
        assertEquals(
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEiT5jDGEksuHWEykoZjauf3xB8pAAJoUo0yxAZrlQNtoSvQSnCKQf8ffaVxFYVRT0XAafB776dew41IkCylmVRQ==",
            PaperKey.publicB64(PaperKey.read("AAAQ EAYE AUDA OCAJ BIFQ YDIO B4IB CEQT CQKR MFYY DENB WHA5 DYPQ")!!),
        )
    }

    @Test fun paperKeySignsForItsPublicKey() {
        val data = "bonjour".toByteArray()
        val sig = Keys.sign(PaperKey.privateKey(raw("paper")), data)
        assertTrue(Keys.verify(k("paper", "pub"), data, sig))
        assertFalse(Keys.verify(k("phone", "pub"), data, sig))
    }

    @Test fun codeTypedLoosely() {
        val code = k("paper", "code")
        assertArrayEquals(raw("paper"), PaperKey.read(code.lowercase().replace(' ', '-')))
        assertArrayEquals(raw("paper"), PaperKey.read(code.replace('O', '0')))
    }

    @Test fun codeTyposRefused() {
        val code = k("paper", "code")
        assertNull(PaperKey.read(code.dropLast(1)))
        assertNull(PaperKey.read(code.dropLast(1) + "R")) // the last 4 bits must be zero
        assertNull(PaperKey.read(code.dropLast(1) + "!"))
    }

    @Test fun newCodesRoundTrip() {
        repeat(20) {
            val bytes = PaperKey.newCode()
            assertArrayEquals(bytes, PaperKey.read(PaperKey.show(bytes)))
            assertEquals(13, PaperKey.groups(bytes).size)
        }
    }

    // ---------------------------------------------------------------- canonical JSON

    @Test fun canonicalForm() {
        val value = Canonical.parse("""{"b":[1,true,"é\n\"\\\u0001/"],"a":{"z":-5,"é":0,"Z":"x"}}""")
        assertEquals("""{"a":{"Z":"x","z":-5,"é":0},"b":[1,true,"é\n\"\\\u0001/"]}""", Canonical.text(value))
    }

    @Test fun signedBytesVector() {
        assertEquals(vectors["device_signed_sha256"]!!.jsonPrimitive.content, Keys.sha256Hex(Control.signedBytes(doc("device").json)))
    }

    @Test fun refusedKinds() {
        for (text in listOf("""{"a":1.5}""", """{"a":null}""", """{"a":1e3}""", "[1]", "nope", """{"a":-0}""")) {
            try { Canonical.parse(text); fail(text) } catch (e: Canonical.Refused) { }
        }
    }

    // ---------------------------------------------------------------- the rules

    @Test fun chainAccepted() {
        Control.accept(doc("first"), null, null)
        Control.accept(doc("device"), doc("first").owners, 1)
        Control.accept(doc("owners"), doc("device").owners, 2)
    }

    @Test fun tamperedRejected() {
        val d = doc("device").json
        val devices = d["devices"]!!.jsonObject
        val one = Control.withState(devices["a1b2c3d4e5f60718"], Control.State.OK)
        val tampered = Control.shape(JsonObject(d + ("devices" to JsonObject(devices + ("a1b2c3d4e5f60718" to one)))))
        refused { Control.accept(tampered, doc("first").owners, 1) }
    }

    @Test fun replayRejected() {
        refused { Control.accept(doc("device"), doc("device").owners, 2) }
        refused { Control.accept(doc("first"), doc("device").owners, 2) }
    }

    @Test fun ownerChangeNeedsTwo() {
        val two = doc("owners")
        val one = Control.shape(JsonObject(two.json + ("sig" to JsonArray((two.json["sig"] as JsonArray).take(1)))))
        refused { Control.accept(one, doc("device").owners, 2) }
        Control.accept(signed(two.json, "phone", "paper"), doc("device").owners, 2)
    }

    @Test fun sameOwnerTwiceCountsOnce() {
        refused { Control.accept(signed(doc("owners").json, "phone", "phone"), doc("device").owners, 2) }
    }

    @Test fun newOwnerDoesNotSignItsOwnArrival() {
        refused { Control.accept(signed(doc("owners").json, "phone", "pc"), doc("device").owners, 2) }
    }

    @Test fun strangerRejected() {
        val next = Control.next(doc("device"), "2026-12-08T13:00:00Z")
        refused { Control.accept(signed(next, "pc"), doc("device").owners, 2) }
        Control.accept(signed(next, "phone"), doc("device").owners, 2)
    }

    @Test fun ownerOrderIsNoChange() {
        val base = doc("device")
        val next = Control.next(base, "2026-12-08T13:00:00Z", base.owners.reversed())
        Control.accept(signed(next, "paper"), base.owners, 2)
    }

    @Test fun firstNeedsPaperAndTwo() {
        val noPaper = Control.unsigned(1, "2026-12-08T12:00:00Z", listOf(owner("phone"), owner("pc")), emptyMap())
        refused { Control.accept(signed(noPaper, "phone", "pc"), null, null) }
        val withPaper = Control.unsigned(1, "2026-12-08T12:00:00Z", listOf(owner("phone"), owner("pc"), owner("paper")), emptyMap())
        Control.accept(signed(withPaper, "pc", "paper"), null, null)
        refused { Control.accept(signed(withPaper, "paper"), null, null) }
    }

    @Test fun badShapes() {
        val base = doc("device").json
        val bad = listOf(
            JsonObject(base + ("v" to JsonPrimitive(2))),
            JsonObject(base + ("v" to JsonPrimitive(true))),
            JsonObject(base + ("seq" to JsonPrimitive(0))),
            JsonObject(base + ("owners" to JsonArray(emptyList()))),
            JsonObject(base + ("devices" to Json.parseToJsonElement("""{"x":{"state":"wiped"}}"""))),
            JsonObject(base + ("devices" to Json.parseToJsonElement("""{"x":{"state":"ok","updates":"yes"}}"""))),
            JsonObject(base + ("owners" to JsonArray(listOf(Control.ownerJson(owner("phone")), Control.ownerJson(owner("phone").copy(id = "phone-other")))))),
            JsonObject(base + ("owners" to JsonArray(listOf(Control.ownerJson(owner("phone").copy(role = "cloud")))))),
            JsonObject(base + ("owners" to JsonArray(listOf(Control.ownerJson(owner("phone").copy(pub = "AAAA")))))),
        )
        for (o in bad) refused { Control.shape(o) }
    }

    // ---------------------------------------------------------------- what a device does

    @Test fun deviceStateLookup() {
        val d = doc("device").device("a1b2c3d4e5f60718")!!
        assertEquals(Control.State.RESTRICTED, d.state)
        assertFalse(d.updatesAllowed)
        assertFalse(d.installsAllowed)
        assertTrue(d.storeAllowed)
        assertNull(doc("device").device("unknown"))
        val q = d.copy(state = Control.State.QUARANTINED, tower = true)
        assertFalse(q.storeAllowed)
        assertFalse(q.towerAllowed)
        val ok = d.copy(state = Control.State.OK, tower = true)
        assertTrue(ok.updatesAllowed && ok.installsAllowed && ok.storeAllowed && ok.towerAllowed)
    }

    @Test fun nextOrdersFollowTheRules() {
        val base = doc("device")
        val restrictAgain = Control.next(base, "2026-12-08T13:00:00Z") { it["a1b2c3d4e5f60718"] = Control.withState(it["a1b2c3d4e5f60718"], Control.State.QUARANTINED) }
        val s = signed(restrictAgain, "phone")
        assertEquals(3L, s.seq)
        assertEquals(Control.State.QUARANTINED, s.device("a1b2c3d4e5f60718")!!.state)
        assertEquals("Tél. Anya", s.device("a1b2c3d4e5f60718")!!.name)
        Control.accept(s, base.owners, base.seq)
        val forgotten = signed(Control.next(base, "2026-12-08T13:00:00Z") { it.remove("a1b2c3d4e5f60718") }, "phone")
        assertNull(forgotten.device("a1b2c3d4e5f60718"))
    }

    @Test fun addSigReplacesTheSameSigner() {
        val j = Control.addSig(Control.addSig(doc("first").json, "x", "1"), "x", "2")
        assertEquals(3, (j["sig"] as JsonArray).size)
    }

    @Test fun fingerprintIgnoresOrder() {
        val o = doc("first").owners
        assertEquals(Control.fingerprint(o), Control.fingerprint(o.reversed()))
        assertEquals(19, Control.fingerprint(o).length)
    }

    @Test fun joinCode() {
        val text = Control.joinJson("a1b2c3d4e5f60718", "Pixel 8", "wupad")
        assertEquals(Control.Join("a1b2c3d4e5f60718", "Pixel 8", "wupad", null), Control.readJoin(text))
        assertNull(Control.readJoin("""{"device":"zz","name":"x","app":"wupad"}"""))
        assertNull(Control.readJoin("""{"device":"a1b2c3d4e5f60718","name":"x","app":"evil"}"""))
        assertNull(Control.readJoin("https://example.com"))
        assertNotNull(Control.readJoin("""{"device":"a1b2c3d4e5f60718","name":"x","app":"wuos","wulink_fpr":"${"ab".repeat(32)}"}""")!!.wulinkFpr)
    }
}
