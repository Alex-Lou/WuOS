package app.wuos.panel

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Bouclier's packets, DNS messages, cache and list (no Android in them). */
class ShieldTest {
    private val v4App = byteArrayOf(10, 111, 222.toByte(), 1)
    private val v4Dns = byteArrayOf(10, 111, 222.toByte(), 2)
    private val v6App = ip6("fd00:7775:6f73::1")
    private val v6Dns = ip6("fd00:7775:6f73::2")

    /** A DNS query for [name] (type A, class IN, RD set), as an app's resolver sends it. */
    private fun dnsQuery(name: String, id: Int = 0x1234, type: Int = 1): ByteArray {
        val out = mutableListOf<Byte>()
        fun u16(v: Int) { out += (v ushr 8).toByte(); out += v.toByte() }
        u16(id); u16(0x0100); u16(1); u16(0); u16(0); u16(0)
        for (label in name.split('.')) { out += label.length.toByte(); label.forEach { out += it.code.toByte() } }
        out += 0
        u16(type); u16(1)
        return out.toByteArray()
    }

    /** The app's packet carrying [dns]: built by swapping a reply, so it has right lengths and checksums too. */
    private fun appPacket(dns: ByteArray, ipv6: Boolean): ByteArray {
        val fromDns = if (ipv6) ShieldPackets.Query(true, v6Dns, v6App, 53, 40000, dns) else ShieldPackets.Query(false, v4Dns, v4App, 53, 40000, dns)
        // Source 10.111.222.1:40000 → 10.111.222.2:53.
        return ShieldPackets.reply(fromDns, dns)
    }

    @Test fun parsesAQueryPacket() {
        val dns = dnsQuery("Ads.Example.com")
        val p = ShieldPackets.parse(appPacket(dns, ipv6 = false))
        assertNotNull(p)
        p!!
        assertFalse(p.ipv6)
        assertArrayEquals(v4App, p.src)
        assertArrayEquals(v4Dns, p.dst)
        assertEquals(40000, p.srcPort)
        assertEquals(53, p.dstPort)
        assertArrayEquals(dns, p.dns)
        val q = ShieldDns.question(p.dns)!!
        assertEquals("ads.example.com", q.name)
        assertEquals(1, q.type)
        assertEquals(1, q.cls)
        assertEquals(dns.size, q.end)
    }

    @Test fun parsesIpv6AndDropsTheRest() {
        val dns = dnsQuery("example.org")
        val p = ShieldPackets.parse(appPacket(dns, ipv6 = true))!!
        assertTrue(p.ipv6)
        assertArrayEquals(v6App, p.src)
        assertArrayEquals(dns, p.dns)
        // TCP, another port, junk: nothing.
        val tcp = appPacket(dns, ipv6 = false).also { it[9] = 6 }
        assertNull(ShieldPackets.parse(tcp))
        val other = appPacket(dns, ipv6 = false).also { it[22] = 0; it[23] = 80 }
        assertNull(ShieldPackets.parse(other))
        assertNull(ShieldPackets.parse(ByteArray(10)))
        assertNull(ShieldPackets.parse(ByteArray(60)))
    }

    @Test fun nxdomainAnswer() {
        val dns = dnsQuery("ads.example.com")
        val q = ShieldDns.question(dns)!!
        val nx = ShieldDns.refuse(dns, q, ShieldDns.NXDOMAIN)
        assertEquals(0x12, nx[0].toInt())
        assertEquals(0x34, nx[1].toInt())
        assertEquals(0x81, nx[2].toInt() and 0xff) // QR, RD copied
        assertEquals(0x83, nx[3].toInt() and 0xff) // RA, NXDOMAIN
        assertEquals(1, ShieldPackets.u16(nx, 4))
        assertEquals(0, ShieldPackets.u16(nx, 6))
        assertEquals(0, ShieldPackets.u16(nx, 8))
        assertEquals(0, ShieldPackets.u16(nx, 10))
        assertArrayEquals(dns.copyOfRange(12, dns.size), nx.copyOfRange(12, nx.size))
        // An answer is not a question.
        assertNull(ShieldDns.question(nx))
        assertEquals(2, ShieldDns.refuse(dns, q, ShieldDns.SERVFAIL)[3].toInt() and 0x0f)
    }

    @Test fun ipv4AndUdpChecksumsMatchKnownGoodValues() {
        // The classic example header (Wikipedia, « IPv4 header checksum »): b861.
        val header = hex("450000730000400040110000c0a80001c0a800c7")
        assertEquals(0xb861, ShieldPackets.ipv4Checksum(header))
        // The NXDOMAIN reply to ads.example.com, checked against an independent computation.
        val dns = dnsQuery("ads.example.com")
        val query = ShieldPackets.parse(appPacket(dns, ipv6 = false))!!
        val reply = ShieldPackets.reply(query, ShieldDns.refuse(dns, ShieldDns.question(dns)!!, ShieldDns.NXDOMAIN))
        assertEquals(20 + 8 + 33, reply.size)
        assertEquals(0x69ce, ShieldPackets.u16(reply, 10))
        assertEquals(0xc84a, ShieldPackets.u16(reply, 26))
        assertArrayEquals(v4Dns, reply.copyOfRange(12, 16))
        assertArrayEquals(v4App, reply.copyOfRange(16, 20))
        assertEquals(53, ShieldPackets.u16(reply, 20))
        assertEquals(40000, ShieldPackets.u16(reply, 22))
        assertEquals(8 + 33, ShieldPackets.u16(reply, 24))
    }

    @Test fun ipv6UdpChecksum() {
        val dns = dnsQuery("ads.example.com")
        val query = ShieldPackets.parse(appPacket(dns, ipv6 = true))!!
        val reply = ShieldPackets.reply(query, ShieldDns.refuse(dns, ShieldDns.question(dns)!!, ShieldDns.NXDOMAIN))
        assertEquals(40 + 8 + 33, reply.size)
        assertEquals(8 + 33, ShieldPackets.u16(reply, 4))
        assertEquals(0xd156, ShieldPackets.u16(reply, 46))
    }

    @Test fun cacheKeepsAndRewritesTheId() {
        var now = 0L
        val cache = DnsCache { now }
        val dns = dnsQuery("example.org")
        val q = ShieldDns.question(dns)!!
        // An answer: the question, then one A record with a TTL of 120 s.
        val answer = dns.copyOf(dns.size + 16).also {
            it[2] = 0x81.toByte(); it[3] = 0x80.toByte(); it[7] = 1
            hex("c00c000100010000007800045db8d822").copyInto(it, dns.size)
        }
        assertEquals(120, ShieldDns.ttl(answer))
        cache.put(q, answer)
        val again = dnsQuery("example.org", id = 0x0042)
        val hit = cache.get(q, again)!!
        assertEquals(0x0042, ShieldDns.id(hit))
        assertArrayEquals(answer.copyOfRange(2, answer.size), hit.copyOfRange(2, hit.size))
        now = 121_000
        assertNull(cache.get(q, again))
        // SERVFAIL is never kept.
        cache.put(q, ShieldDns.refuse(dns, q, ShieldDns.SERVFAIL))
        assertNull(cache.get(q, again))
    }

    @Test fun blocksParentsNotSiblingsNorTlds() {
        val list = ShieldList(setOf("ads.example.com", "tracker.net", "com"))
        assertTrue(list.blocks("ads.example.com"))
        assertTrue(list.blocks("x.y.ads.example.com."))
        assertTrue(list.blocks("Cdn.Tracker.NET"))
        assertFalse(list.blocks("example.com"))
        assertFalse(list.blocks("www.example.com"))
        assertFalse(list.blocks("badads.example.com"))
        // « com » listed: still never matched alone.
        assertFalse(list.blocks("shop.example.org"))
        assertFalse(list.blocks("google.com"))
        assertFalse(list.blocks("com"))
        // The phone's own checks and WuOS's updates never.
        assertFalse(ShieldList(setOf("gstatic.com", "github.com")).blocks("connectivitycheck.gstatic.com"))
        assertFalse(ShieldList(setOf("github.com")).blocks("github.com"))
    }

    @Test fun parsesListsLeniently() {
        val text = """
            # Title: oisd small
            ! another comment

            ads.example.com
            *.tracker.net
            .pixel.org
            0.0.0.0 hosts.example
            Upper.Case.COM.
            localhost
            not a domain!
            spaced.example   # trailing comment
        """.trimIndent()
        assertEquals(
            setOf("ads.example.com", "tracker.net", "pixel.org", "hosts.example", "upper.case.com", "spaced.example"),
            ShieldList.parse(text),
        )
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun ip6(s: String) = java.net.InetAddress.getByName(s).address
}
