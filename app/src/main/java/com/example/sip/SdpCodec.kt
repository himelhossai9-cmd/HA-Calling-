package com.example.sip

enum class MediaDirection(val sdpAttr: String) {
    SENDRECV("sendrecv"),
    SENDONLY("sendonly"),
    RECVONLY("recvonly"),
    INACTIVE("inactive")
}

data class SdpMediaOffer(
    val remoteIp: String,
    val remotePort: Int,
    val payloadType: Int,
    val codecName: String,
    val telephoneEventPayloadType: Int,
    val direction: MediaDirection
)

/**
 * RFC 4566 SDP Offer/Answer builder and parser for G.711 PCMU (0), PCMA (8),
 * and RFC 4733 telephone-event DTMF (101).
 */
object SdpCodec {

    fun buildAudioSdp(
        localOrPublicIp: String,
        rtpPort: Int,
        sessionId: Long = System.currentTimeMillis() / 1000L,
        sessionVersion: Long = 1L,
        preferredPayloads: List<Int> = listOf(0, 8),
        direction: MediaDirection = MediaDirection.SENDRECV
    ): String {
        val payloadTokens = (preferredPayloads + 101).joinToString(" ")
        val sb = StringBuilder()
        sb.append("v=0\r\n")
        sb.append("o=hacalling $sessionId $sessionVersion IN IP4 $localOrPublicIp\r\n")
        sb.append("s=HA Calling VoIP\r\n")
        sb.append("c=IN IP4 $localOrPublicIp\r\n")
        sb.append("t=0 0\r\n")
        sb.append("m=audio $rtpPort RTP/AVP $payloadTokens\r\n")
        if (preferredPayloads.contains(0)) {
            sb.append("a=rtpmap:0 PCMU/8000\r\n")
        }
        if (preferredPayloads.contains(8)) {
            sb.append("a=rtpmap:8 PCMA/8000\r\n")
        }
        sb.append("a=rtpmap:101 telephone-event/8000\r\n")
        sb.append("a=fmtp:101 0-16\r\n")
        sb.append("a=ptime:20\r\n")
        sb.append("a=${direction.sdpAttr}\r\n")
        return sb.toString()
    }

    fun parseAudioSdp(sdp: String): SdpMediaOffer? {
        if (sdp.isBlank()) return null
        val lines = sdp.split(Regex("\r?\n")).map { it.trim() }.filter { it.isNotEmpty() }

        var sessionIp = ""
        var mediaIp = ""
        var audioPort = 0
        val offeredPayloads = mutableListOf<Int>()
        var telephoneEventPt = 101
        var direction = MediaDirection.SENDRECV
        var inAudioSection = false

        for (line in lines) {
            when {
                line.startsWith("c=IN IP4 ", ignoreCase = true) -> {
                    val ip = line.substringAfter("c=IN IP4 ").trim().substringBefore("/")
                    if (inAudioSection) mediaIp = ip else sessionIp = ip
                }
                line.startsWith("m=audio ", ignoreCase = true) -> {
                    inAudioSection = true
                    val parts = line.split(Regex("\\s+"))
                    audioPort = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    offeredPayloads.clear()
                    for (i in 3 until parts.size) {
                        parts[i].toIntOrNull()?.let { offeredPayloads.add(it) }
                    }
                }
                line.startsWith("m=") -> {
                    inAudioSection = false
                }
                inAudioSection && line.startsWith("a=rtpmap:", ignoreCase = true) -> {
                    val after = line.substringAfter("a=rtpmap:")
                    val pt = after.substringBefore(" ").toIntOrNull()
                    val codec = after.substringAfter(" ", "").uppercase()
                    if (pt != null && codec.startsWith("TELEPHONE-EVENT")) {
                        telephoneEventPt = pt
                    }
                }
                inAudioSection && line.equals("a=sendonly", ignoreCase = true) -> {
                    direction = MediaDirection.SENDONLY
                }
                inAudioSection && line.equals("a=recvonly", ignoreCase = true) -> {
                    direction = MediaDirection.RECVONLY
                }
                inAudioSection && line.equals("a=inactive", ignoreCase = true) -> {
                    direction = MediaDirection.INACTIVE
                }
                inAudioSection && line.equals("a=sendrecv", ignoreCase = true) -> {
                    direction = MediaDirection.SENDRECV
                }
            }
        }

        val finalIp = mediaIp.ifBlank { sessionIp }
        if (finalIp.isBlank() || audioPort <= 0) return null

        val chosenPt = when {
            offeredPayloads.contains(0) -> 0
            offeredPayloads.contains(8) -> 8
            else -> offeredPayloads.firstOrNull { it != telephoneEventPt } ?: 0
        }
        val codecName = if (chosenPt == 8) "PCMA" else "PCMU"

        return SdpMediaOffer(
            remoteIp = finalIp,
            remotePort = audioPort,
            payloadType = chosenPt,
            codecName = codecName,
            telephoneEventPayloadType = telephoneEventPt,
            direction = direction
        )
    }
}
