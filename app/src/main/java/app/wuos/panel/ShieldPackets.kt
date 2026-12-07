package app.wuos.panel

/**
 * The Bouclier's packets, pure Kotlin (tested without Android): the tunnel
 * only ever sees DNS, so all it must read is an IPv4 or IPv6 packet carrying
 * UDP to port 53, and all it must write is the same, the other way round.
 * Anything else is dropped (nothing else is routed into the tunnel anyway).
 */
object ShieldPackets {
    /** A DNS query as it arrived: who asked (to answer them), and the DNS message itself. */
    class Query(val ipv6: Boolean, val src: ByteArray, val dst: ByteArray, val srcPort: Int, val dstPort: Int, val dns: ByteArray)

    private const val UDP = 17

    /** The DNS query in [packet] (its first [length] bytes), or null for anything else. */
    fun parse(packet: ByteArray, length: Int = packet.size): Query? {
        if (length < 20) return null
        return when (packet[0].toInt() ushr 4) {
            4 -> parse4(packet, length)
            6 -> parse6(packet, length)
            else -> null
        }
    }

    private fun parse4(p: ByteArray, length: Int): Query? {
        val ihl = (p[0].toInt() and 0x0f) * 4
        val total = minOf(u16(p, 2), length)
        if (ihl < 20 || total < ihl + 8 || p[9].toInt() != UDP) return null
        // Fragments (more to come, or not the first): DNS queries never need them, dropped.
        if (u16(p, 6) and 0x3fff != 0) return null
        return udp(false, p.copyOfRange(12, 16), p.copyOfRange(16, 20), p, ihl, total)
    }

    private fun parse6(p: ByteArray, length: Int): Query? {
        if (length < 48) return null
        // Extension headers are not followed: a DNS query never carries any.
        if (p[6].toInt() != UDP) return null
        val total = minOf(40 + u16(p, 4), length)
        return udp(true, p.copyOfRange(8, 24), p.copyOfRange(24, 40), p, 40, total)
    }

    private fun udp(ipv6: Boolean, src: ByteArray, dst: ByteArray, p: ByteArray, at: Int, total: Int): Query? {
        if (total < at + 8) return null
        val dstPort = u16(p, at + 2)
        if (dstPort != 53) return null
        val end = minOf(at + u16(p, at + 4), total)
        if (end < at + 8 + 12) return null // not even a DNS header
        return Query(ipv6, src, dst, u16(p, at), dstPort, p.copyOfRange(at + 8, end))
    }

    /** The answer [dns] to [q], as the packet the asking app expects: addresses and ports swapped, lengths and checksums right. */
    fun reply(q: Query, dns: ByteArray): ByteArray {
        val src = q.dst
        val dst = q.src
        val udpLen = 8 + dns.size
        val head = if (q.ipv6) 40 else 20
        val out = ByteArray(head + udpLen)
        if (q.ipv6) {
            out[0] = 0x60
            put16(out, 4, udpLen)
            out[6] = UDP.toByte()
            out[7] = 64 // hop limit
            src.copyInto(out, 8)
            dst.copyInto(out, 24)
        } else {
            out[0] = 0x45
            put16(out, 2, out.size)
            put16(out, 6, 0x4000) // don't fragment
            out[8] = 64 // time to live
            out[9] = UDP.toByte()
            src.copyInto(out, 12)
            dst.copyInto(out, 16)
            put16(out, 10, ipv4Checksum(out))
        }
        put16(out, head, q.dstPort)
        put16(out, head + 2, q.srcPort)
        put16(out, head + 4, udpLen)
        dns.copyInto(out, head + 8)
        put16(out, head + 6, udpChecksum(src, dst, out, head, udpLen))
        return out
    }

    /** The IPv4 header's checksum (the first 20 bytes, its own checksum field counted as zero). */
    fun ipv4Checksum(p: ByteArray): Int {
        var sum = 0L
        for (i in 0 until 20 step 2) if (i != 10) sum += u16(p, i)
        return fold(sum)
    }

    /**
     * UDP's checksum over the pseudo-header (both addresses, protocol, length)
     * and the UDP header and data at [at] (its checksum field counted as zero).
     * Mandatory with IPv6; computed for IPv4 too. Zero is sent as 0xffff.
     */
    fun udpChecksum(src: ByteArray, dst: ByteArray, p: ByteArray, at: Int, udpLen: Int): Int {
        var sum = 0L
        for (i in src.indices step 2) sum += u16(src, i)
        for (i in dst.indices step 2) sum += u16(dst, i)
        sum += UDP + udpLen
        var i = 0
        while (i < udpLen) {
            if (i != 6) {
                val hi = p[at + i].toInt() and 0xff
                val lo = if (i + 1 < udpLen) p[at + i + 1].toInt() and 0xff else 0
                sum += (hi shl 8) or lo
            }
            i += 2
        }
        return fold(sum).let { if (it == 0) 0xffff else it }
    }

    private fun fold(s: Long): Int {
        var sum = s
        while (sum ushr 16 != 0L) sum = (sum and 0xffff) + (sum ushr 16)
        return (sum.inv() and 0xffff).toInt()
    }

    fun u16(b: ByteArray, at: Int) = ((b[at].toInt() and 0xff) shl 8) or (b[at + 1].toInt() and 0xff)

    fun put16(b: ByteArray, at: Int, v: Int) {
        b[at] = (v ushr 8).toByte()
        b[at + 1] = v.toByte()
    }
}
