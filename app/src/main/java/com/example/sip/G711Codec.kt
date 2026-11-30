package com.example.sip

/**
 * Pure Kotlin G.711 u-law (PCMU, PT=0) and A-law (PCMA, PT=8) audio codec
 * plus RFC 4733 telephone-event DTMF packet encoder.
 */
object G711Codec {

    private const val BIAS = 0x84
    private const val CLIP = 32635

    private val ulawToLinear = ShortArray(256)
    private val alawToLinear = ShortArray(256)

    init {
        for (i in 0 until 256) {
            ulawToLinear[i] = decodeUlawSample(i.toByte())
            alawToLinear[i] = decodeAlawSample(i.toByte())
        }
    }

    fun encodePcmToUlaw(pcm: ShortArray, count: Int, out: ByteArray) {
        for (i in 0 until count) {
            out[i] = linearToUlaw(pcm[i].toInt())
        }
    }

    fun decodeUlawToPcm(ulaw: ByteArray, offset: Int, length: Int, out: ShortArray) {
        for (i in 0 until length) {
            out[i] = ulawToLinear[ulaw[offset + i].toInt() and 0xFF]
        }
    }

    fun encodePcmToAlaw(pcm: ShortArray, count: Int, out: ByteArray) {
        for (i in 0 until count) {
            out[i] = linearToAlaw(pcm[i].toInt())
        }
    }

    fun decodeAlawToPcm(alaw: ByteArray, offset: Int, length: Int, out: ShortArray) {
        for (i in 0 until length) {
            out[i] = alawToLinear[alaw[offset + i].toInt() and 0xFF]
        }
    }

    fun linearToUlaw(sampleIn: Int): Byte {
        var sample = sampleIn
        val sign = if (sample < 0) {
            sample = -sample
            0x80
        } else {
            0x00
        }
        if (sample > CLIP) sample = CLIP
        sample += BIAS

        var exponent = 7
        var expMask = 0x4000
        while (exponent > 0 && (sample and expMask) == 0) {
            exponent--
            expMask = expMask shr 1
        }
        val mantissa = (sample shr (exponent + 3)) and 0x0F
        return (sign or (exponent shl 4) or mantissa).inv().toByte()
    }

    private fun decodeUlawSample(ulawByte: Byte): Short {
        val u = ulawByte.toInt().inv() and 0xFF
        val sign = u and 0x80
        val exponent = (u shr 4) and 0x07
        val mantissa = u and 0x0F
        var sample = ((mantissa shl 3) + BIAS) shl exponent
        sample -= BIAS
        return (if (sign != 0) -sample else sample).toShort()
    }

    fun linearToAlaw(sampleIn: Int): Byte {
        var sample = sampleIn
        val mask: Int
        if (sample >= 0) {
            mask = 0xD5
        } else {
            mask = 0x55
            sample = -sample - 1
            if (sample < 0) sample = 0
        }
        if (sample > 32767) sample = 32767

        var seg = 0
        var threshold = 0xFF
        while (seg < 7 && sample > threshold) {
            seg++
            threshold = (threshold shl 1) + 1
        }
        val aval = if (seg == 0) {
            (sample shr 4) and 0x0F
        } else {
            (seg shl 4) or ((sample shr (seg + 3)) and 0x0F)
        }
        return (aval xor mask).toByte()
    }

    private fun decodeAlawSample(alawByte: Byte): Short {
        val a = alawByte.toInt() xor 0x55
        var t = (a and 0x0F) shl 4
        val seg = (a and 0x70) ushr 4
        t = when (seg) {
            0 -> t + 8
            1 -> t + 0x108
            else -> (t + 0x108) shl (seg - 1)
        }
        return (if ((a and 0x80) != 0) t else -t).toShort()
    }

    fun dtmfCharToEventCode(digit: Char): Int? = when (digit.uppercaseChar()) {
        '0' -> 0
        '1' -> 1
        '2' -> 2
        '3' -> 3
        '4' -> 4
        '5' -> 5
        '6' -> 6
        '7' -> 7
        '8' -> 8
        '9' -> 9
        '*' -> 10
        '#' -> 11
        'A' -> 12
        'B' -> 13
        'C' -> 14
        'D' -> 15
        else -> null
    }

    /**
     * Builds 4-byte RFC 4733 telephone-event RTP payload.
     */
    fun buildRfc4733Payload(
        eventCode: Int,
        isEnd: Boolean,
        volume: Int = 10,
        durationSamples: Int = 1600
    ): ByteArray {
        val endFlag = if (isEnd) 0x80 else 0x00
        return byteArrayOf(
            (eventCode and 0xFF).toByte(),
            (endFlag or (volume and 0x3F)).toByte(),
            ((durationSamples shr 8) and 0xFF).toByte(),
            (durationSamples and 0xFF).toByte()
        )
    }
}
