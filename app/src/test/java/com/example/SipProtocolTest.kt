package com.example

import com.example.sip.DigestAuth
import com.example.sip.G711Codec
import com.example.sip.MediaDirection
import com.example.sip.SdpCodec
import com.example.sip.SipMessage
import com.example.sip.StunClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.abs

class SipProtocolTest {

    @Test
    fun `sip message parses compact headers and rport received`() {
        val raw = (
            "SIP/2.0 200 OK\r\n" +
                "v: SIP/2.0/UDP 192.168.1.10:5060;received=203.0.113.45;rport=61420;branch=z9hG4bK123\r\n" +
                "f: <sip:1001@pbx.example.com>;tag=abc\r\n" +
                "t: <sip:1001@pbx.example.com>;tag=xyz\r\n" +
                "i: call-id-42\r\n" +
                "CSeq: 101 REGISTER\r\n" +
                "m: <sip:1001@203.0.113.45:61420>;expires=300\r\n" +
                "l: 0\r\n\r\n"
            ).toByteArray()

        val msg = SipMessage.parse(raw)
        assertNotNull(msg)
        msg!!
        assertEquals(200, msg.statusCode)
        assertEquals("call-id-42", msg.callId)
        assertEquals(101, msg.cseqNumber)
        assertEquals("REGISTER", msg.cseqMethod)
        assertEquals("203.0.113.45", msg.extractViaReceived())
        assertEquals(61420, msg.extractViaRport())
        assertEquals(300, msg.extractContactExpires())
    }

    @Test
    fun `digest auth generates valid authorization header`() {
        val chal = DigestAuth.parseChallenge(
            """Digest realm="sip.example.com", nonce="dcd98b7102dd2f0e8b11d0f600bfb0c093", qop="auth", algorithm=MD5""",
            isProxy = false
        )
        assertNotNull(chal)
        val header = DigestAuth.buildAuthorizationHeader(
            challenge = chal!!,
            username = "1001",
            password = "secret",
            method = "REGISTER",
            digestUri = "sip:sip.example.com"
        )
        assertTrue(header.contains("username=\"1001\""))
        assertTrue(header.contains("realm=\"sip.example.com\""))
        assertTrue(header.contains("qop=auth"))
        assertTrue(header.contains("response=\""))
    }

    @Test
    fun `sdp offer build and parse round trip`() {
        val sdp = SdpCodec.buildAudioSdp(
            localOrPublicIp = "203.0.113.10",
            rtpPort = 40020,
            preferredPayloads = listOf(0, 8),
            direction = MediaDirection.SENDRECV
        )
        val parsed = SdpCodec.parseAudioSdp(sdp)
        assertNotNull(parsed)
        assertEquals("203.0.113.10", parsed!!.remoteIp)
        assertEquals(40020, parsed.remotePort)
        assertEquals(0, parsed.payloadType)
        assertEquals(101, parsed.telephoneEventPayloadType)
        assertEquals(MediaDirection.SENDRECV, parsed.direction)
    }

    @Test
    fun `g711 ulaw and alaw codecs preserve speech polarity and magnitude`() {
        val pcm = shortArrayOf(0, 1200, -1200, 12000, -12000)
        val ulaw = ByteArray(pcm.size)
        val decodedU = ShortArray(pcm.size)
        G711Codec.encodePcmToUlaw(pcm, pcm.size, ulaw)
        G711Codec.decodeUlawToPcm(ulaw, 0, ulaw.size, decodedU)
        for (i in pcm.indices) {
            assertTrue("u-law error too large at $i", abs(pcm[i] - decodedU[i]) < 500)
        }

        val alaw = ByteArray(pcm.size)
        val decodedA = ShortArray(pcm.size)
        G711Codec.encodePcmToAlaw(pcm, pcm.size, alaw)
        G711Codec.decodeAlawToPcm(alaw, 0, alaw.size, decodedA)
        for (i in pcm.indices) {
            assertTrue("A-law error too large at $i", abs(pcm[i] - decodedA[i]) < 500)
        }
    }

    @Test
    fun `stun xor mapped address decodes public ip and port`() {
        val txId = ByteArray(12) { (it + 1).toByte() }
        // Public IP 203.0.113.55 port 54321
        val magic = 0x2112A442
        val xorPort = 54321 xor (magic ushr 16)
        val ipBytes = byteArrayOf(203.toByte(), 0, 113, 55)
        val magicBytes = ByteBuffer.allocate(4).putInt(magic).array()
        val xorIp = ByteArray(4) { i -> (ipBytes[i].toInt() xor magicBytes[i].toInt()).toByte() }

        val packet = ByteBuffer.allocate(32).apply {
            putShort(0x0101.toShort()) // Binding Response
            putShort(12.toShort())     // Attr len = 12
            putInt(magic)
            put(txId)
            putShort(0x0020.toShort()) // XOR-MAPPED-ADDRESS
            putShort(8.toShort())
            put(0)
            put(1) // IPv4
            putShort(xorPort.toShort())
            put(xorIp)
        }.array()

        val decoded = StunClient.parseBindingResponse(packet, packet.size, txId)
        assertEquals("203.0.113.55" to 54321, decoded)
    }
}
