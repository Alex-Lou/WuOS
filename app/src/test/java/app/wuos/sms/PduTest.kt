package app.wuos.sms

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PduTest {
    private fun bytes(vararg x: Int) = ByteArray(x.size) { x[it].toByte() }
    private fun text(s: String) = s.toByteArray() + 0

    @Test fun readsANotice() {
        // From: length, 0x80 (« address present »), the address.
        val from = bytes(0x80) + text("+33612345678/TYPE=PLMN")
        val full = bytes(0x8C, 0x82) + bytes(0x98) + text("tx42") + bytes(0x8D, 0x92) +
            bytes(0x89, from.size) + from + bytes(0x8A, 0x80) + bytes(0x8E, 0x02, 0x10, 0x00) +
            bytes(0x88, 0x05, 0x81, 0x03, 0x01, 0x51, 0x80) + bytes(0x83) + text("http://mms.example/abc")
        assertEquals(Pdu.NOTIFICATION_IND, Pdu.type(full))
        val n = Pdu.notice(full)!!
        assertEquals("tx42", n.transactionId)
        assertEquals("http://mms.example/abc", n.location)
        assertEquals("+33612345678", n.from)
        assertEquals(4096L, n.size)
    }

    @Test fun notANotice() {
        assertNull(Pdu.notice(bytes(0x8C, 0x84)))
        assertNull(Pdu.notice(bytes(0x01, 0x02)))
    }

    @Test fun sendReqReadsBackAsRetrieved() {
        val photo = ByteArray(300) { it.toByte() }
        val parts = listOf(Pdu.Part("image/jpeg", "photo.jpg", null, photo), Pdu.Part("text/plain", "text.txt", 106, "Salut é 🐺".toByteArray()))
        val sent = Pdu.sendReq("t1", listOf("+33 6 12 34 56 78", "ami@example.org"), parts, "Sujet é")
        assertEquals(Pdu.SEND_REQ, Pdu.type(sent))
        // The same bytes, as a downloaded MMS (only the message type differs).
        val asRetrieved = sent.copyOf().also { it[1] = 0x84.toByte() }
        val r = Pdu.retrieved(asRetrieved)!!
        assertEquals(listOf("+33612345678", "ami@example.org"), r.to)
        assertEquals("Sujet é", r.subject)
        assertEquals("application/vnd.wap.multipart.mixed", r.contentType)
        assertEquals(2, r.parts.size)
        assertEquals("image/jpeg", r.parts[0].type)
        assertEquals("photo.jpg", r.parts[0].name)
        assertArrayEquals(photo, r.parts[0].data)
        assertEquals("Salut é 🐺", r.parts[1].text())
        assertEquals(106, r.parts[1].charset)
    }

    @Test fun notifyRespIsShort() {
        val b = Pdu.notifyResp("tx42")
        assertEquals(Pdu.NOTIFYRESP_IND, Pdu.type(b))
        assertEquals(0x81, b.last().toInt() and 0xFF)
    }

    @Test fun addresses() {
        assertEquals("+33612345678", Pdu.address("+33612345678/TYPE=PLMN"))
        assertEquals("+33612345678/TYPE=PLMN", Pdu.toAddress("+33 6 12 34 56 78"))
        assertEquals("a@b.fr", Pdu.toAddress("a@b.fr"))
    }

    @Test fun longPartsUseUintvar() {
        val big = ByteArray(70_000) { 7 }
        val sent = Pdu.sendReq("t", listOf("+331"), listOf(Pdu.Part("image/png", "p.png", null, big)))
        val r = Pdu.retrieved(sent.copyOf().also { it[1] = 0x84.toByte() })!!
        assertEquals(70_000, r.parts[0].data.size)
    }
}
