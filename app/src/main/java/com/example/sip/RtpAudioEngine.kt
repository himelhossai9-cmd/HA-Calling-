package com.example.sip

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import com.example.model.NetworkQuality
import com.example.model.QualityLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.ConcurrentSkipListMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Full-duplex 8kHz G.711 (PCMU/PCMA) RTP audio engine with:
 * - Hardware AcousticEchoCanceler, NoiseSuppressor, AutomaticGainControl
 * - Adaptive jitter buffer for transient mobile-data / Wi-Fi jitter resilience
 * - RFC 4733 DTMF event injection
 * - Real-time jitter & packet loss quality metrics
 */
class RtpAudioEngine {

    private var rtpSocket: DatagramSocket? = null
    private var scope: CoroutineScope? = null

    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val onHold = AtomicBoolean(false)

    private var remoteAddr: InetAddress? = null
    private var remotePort: Int = 0
    private var payloadType: Int = 0 // 0=PCMU, 8=PCMA
    private var dtmfPayloadType: Int = 101

    private val sequenceNum = AtomicInteger(SecureRandom().nextInt(30000))
    private val rtpTimestamp = AtomicInteger(SecureRandom().nextInt(100000))
    private val ssrc = SecureRandom().nextInt()

    private val _quality = MutableStateFlow(NetworkQuality())
    val quality: StateFlow<NetworkQuality> = _quality.asStateFlow()

    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null

    private val jitterBuffer = ConcurrentSkipListMap<Int, ByteArray>()

    fun prepareSocket(): Int {
        closeSocketOnly()
        val sock = DatagramSocket(0)
        sock.reuseAddress = true
        rtpSocket = sock
        return sock.localPort
    }

    fun getSocket(): DatagramSocket? = rtpSocket

    @SuppressLint("MissingPermission")
    fun start(
        remoteIp: String,
        remotePort: Int,
        payloadType: Int = 0,
        dtmfPayloadType: Int = 101,
        networkType: String = "Wi-Fi",
        baseRttMs: Int = 25
    ) {
        stopMediaLoopsOnly()
        this.remoteAddr = InetAddress.getByName(remoteIp)
        this.remotePort = remotePort
        this.payloadType = payloadType
        this.dtmfPayloadType = dtmfPayloadType

        val codecLabel = if (payloadType == 8) "PCMA/8k" else "PCMU/8k"
        _quality.value = NetworkQuality(
            level = QualityLevel.GOOD,
            rttMs = baseRttMs,
            jitterMs = 0,
            packetLossPct = 0f,
            codec = codecLabel,
            networkType = networkType
        )

        if (rtpSocket == null || rtpSocket?.isClosed == true) {
            prepareSocket()
        }

        running.set(true)
        val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = engineScope

        // Send initial symmetric NAT RTP hole-punch packets
        engineScope.launch { sendNatHolePunch() }

        // Start capture + transmit loop
        engineScope.launch { runCaptureAndSendLoop() }

        // Start UDP receive + jitter buffer fill loop
        engineScope.launch { runReceiveLoop() }

        // Start adaptive jitter playout loop
        engineScope.launch { runPlayoutLoop(codecLabel, networkType, baseRttMs) }
    }

    fun updateRemoteEndpoint(remoteIp: String, remotePort: Int, networkType: String) {
        try {
            this.remoteAddr = InetAddress.getByName(remoteIp)
            this.remotePort = remotePort
            _quality.value = _quality.value.copy(networkType = networkType)
            scope?.launch { sendNatHolePunch() }
        } catch (_: Throwable) {
        }
    }

    fun updateNetworkLabel(networkType: String, rttMs: Int? = null) {
        _quality.value = _quality.value.copy(
            networkType = networkType,
            rttMs = rttMs ?: _quality.value.rttMs
        )
    }

    fun setMuted(mute: Boolean) {
        muted.set(mute)
    }

    fun setOnHold(hold: Boolean) {
        onHold.set(hold)
        if (hold) {
            jitterBuffer.clear()
        }
    }

    fun sendDtmf(digit: Char) {
        val code = G711Codec.dtmfCharToEventCode(digit) ?: return
        val targetAddr = remoteAddr ?: return
        val sock = rtpSocket ?: return
        val port = remotePort
        if (port <= 0) return

        scope?.launch {
            try {
                val eventTs = rtpTimestamp.get()
                // 3 start/continuation packets + 3 end packets per RFC 4733
                for (i in 0 until 3) {
                    val payload = G711Codec.buildRfc4733Payload(
                        eventCode = code,
                        isEnd = false,
                        durationSamples = (i + 1) * 320
                    )
                    val pkt = buildRtpPacket(
                        pt = dtmfPayloadType,
                        marker = (i == 0),
                        seq = sequenceNum.incrementAndGet(),
                        timestamp = eventTs,
                        payload = payload,
                        payloadLength = payload.size
                    )
                    sock.send(DatagramPacket(pkt, pkt.size, targetAddr, port))
                    delay(20)
                }
                for (i in 0 until 3) {
                    val payload = G711Codec.buildRfc4733Payload(
                        eventCode = code,
                        isEnd = true,
                        durationSamples = 1280
                    )
                    val pkt = buildRtpPacket(
                        pt = dtmfPayloadType,
                        marker = false,
                        seq = sequenceNum.incrementAndGet(),
                        timestamp = eventTs,
                        payload = payload,
                        payloadLength = payload.size
                    )
                    sock.send(DatagramPacket(pkt, pkt.size, targetAddr, port))
                    delay(15)
                }
            } catch (_: Throwable) {
            }
        }
    }

    private suspend fun sendNatHolePunch() {
        val sock = rtpSocket ?: return
        val addr = remoteAddr ?: return
        if (remotePort <= 0) return
        val silence = ByteArray(160) { if (payloadType == 8) 0xD5.toByte() else 0xFF.toByte() }
        repeat(3) {
            try {
                val pkt = buildRtpPacket(
                    pt = payloadType,
                    marker = (it == 0),
                    seq = sequenceNum.incrementAndGet(),
                    timestamp = rtpTimestamp.addAndGet(160),
                    payload = silence,
                    payloadLength = silence.size
                )
                sock.send(DatagramPacket(pkt, pkt.size, addr, remotePort))
            } catch (_: Throwable) {
            }
            delay(20)
        }
    }

    @SuppressLint("MissingPermission")
    private fun runCaptureAndSendLoop() {
        val sampleRate = 8000
        val frameSize = 160 // 20ms at 8kHz
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(frameSize * 4)

        var recorder: AudioRecord? = null
        try {
            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                return
            }

            val sessionId = recorder.audioSessionId
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }
            if (AutomaticGainControl.isAvailable()) {
                agc = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            }

            recorder.startRecording()
            val pcmBuf = ShortArray(frameSize)
            val encodedBuf = ByteArray(frameSize)
            val silenceByte = if (payloadType == 8) 0xD5.toByte() else 0xFF.toByte()

            while (running.get()) {
                val read = recorder.read(pcmBuf, 0, frameSize)
                if (read <= 0) continue

                val addr = remoteAddr ?: continue
                val sock = rtpSocket ?: break
                if (remotePort <= 0 || sock.isClosed) continue

                if (onHold.get()) {
                    Thread.sleep(20)
                    continue
                }

                if (muted.get()) {
                    encodedBuf.fill(silenceByte, 0, read)
                } else if (payloadType == 8) {
                    G711Codec.encodePcmToAlaw(pcmBuf, read, encodedBuf)
                } else {
                    G711Codec.encodePcmToUlaw(pcmBuf, read, encodedBuf)
                }

                val rtpPacket = buildRtpPacket(
                    pt = payloadType,
                    marker = false,
                    seq = sequenceNum.incrementAndGet(),
                    timestamp = rtpTimestamp.addAndGet(read),
                    payload = encodedBuf,
                    payloadLength = read
                )
                runCatching {
                    sock.send(DatagramPacket(rtpPacket, rtpPacket.size, addr, remotePort))
                }
            }
        } catch (_: Throwable) {
            // Audio capture stopped or permission unavailable
        } finally {
            runCatching { aec?.release() }
            runCatching { ns?.release() }
            runCatching { agc?.release() }
            aec = null
            ns = null
            agc = null
            runCatching {
                recorder?.stop()
                recorder?.release()
            }
        }
    }

    private fun runReceiveLoop() {
        val sock = rtpSocket ?: return
        runCatching { sock.soTimeout = 150 }
        val buf = ByteArray(2048)
        val packet = DatagramPacket(buf, buf.size)

        var lastArrivalNs = 0L
        var lastRtpTs = 0L
        var jitterEstimate = 0.0
        var highestSeq = -1
        var expectedPackets = 0
        var receivedPackets = 0

        while (running.get() && !sock.isClosed) {
            try {
                sock.receive(packet)
                val len = packet.length
                if (len < 12) continue

                val version = (buf[0].toInt() ushr 6) and 0x03
                if (version != 2) continue

                val cc = buf[0].toInt() and 0x0F
                val hasExtension = (buf[0].toInt() and 0x10) != 0
                val pt = buf[1].toInt() and 0x7F
                val seq = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)
                val ts = ((buf[4].toLong() and 0xFF) shl 24) or
                    ((buf[5].toLong() and 0xFF) shl 16) or
                    ((buf[6].toLong() and 0xFF) shl 8) or
                    (buf[7].toLong() and 0xFF)

                var headerSize = 12 + cc * 4
                if (hasExtension && len >= headerSize + 4) {
                    val extLenWords = ((buf[headerSize + 2].toInt() and 0xFF) shl 8) or
                        (buf[headerSize + 3].toInt() and 0xFF)
                    headerSize += 4 + extLenWords * 4
                }
                if (headerSize >= len) continue
                if (pt != 0 && pt != 8) continue // Play PCMU/PCMA audio frames

                // RFC 3550 interarrival jitter estimation
                val nowNs = System.nanoTime()
                if (lastArrivalNs != 0L) {
                    val arrivalDiffMs = (nowNs - lastArrivalNs) / 1_000_000.0
                    val tsDiffMs = (ts - lastRtpTs) / 8.0
                    val d = abs(arrivalDiffMs - tsDiffMs)
                    jitterEstimate += (d - jitterEstimate) / 16.0
                }
                lastArrivalNs = nowNs
                lastRtpTs = ts

                receivedPackets++
                if (highestSeq == -1) {
                    highestSeq = seq
                    expectedPackets = 1
                } else {
                    val delta = (seq - highestSeq) and 0xFFFF
                    if (delta in 1..1000) {
                        expectedPackets += delta
                        highestSeq = seq
                    } else if (delta == 0) {
                        expectedPackets++
                    }
                }

                if (!onHold.get()) {
                    val payload = buf.copyOfRange(headerSize, len)
                    if (jitterBuffer.size > 40) {
                        jitterBuffer.pollFirstEntry()
                    }
                    jitterBuffer[seq] = payload
                }

                if (receivedPackets % 25 == 0 && expectedPackets > 0) {
                    val lost = (expectedPackets - receivedPackets).coerceAtLeast(0)
                    val lossPct = (lost * 100f / expectedPackets.toFloat()).coerceIn(0f, 100f)
                    val jitterMs = jitterEstimate.toInt().coerceIn(0, 999)
                    val cur = _quality.value
                    val level = when {
                        lossPct < 1.5f && jitterMs < 20 && cur.rttMs < 120 -> QualityLevel.EXCELLENT
                        lossPct < 4.0f && jitterMs < 45 && cur.rttMs < 220 -> QualityLevel.GOOD
                        lossPct < 9.0f && jitterMs < 90 -> QualityLevel.FAIR
                        else -> QualityLevel.POOR
                    }
                    _quality.value = cur.copy(
                        level = level,
                        jitterMs = jitterMs,
                        packetLossPct = lossPct
                    )
                }
            } catch (_: java.net.SocketTimeoutException) {
                // Normal poll cycle
            } catch (_: Throwable) {
                if (!running.get()) break
            }
        }
    }

    private suspend fun runPlayoutLoop(codecLabel: String, networkType: String, baseRttMs: Int) {
        val sampleRate = 8000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(160 * 6)

        var track: AudioTrack? = null
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            track.play()
            val pcmOut = ShortArray(320)

            // Wait briefly to pre-buffer 2 frames (40ms) for smooth jitter absorption
            while (running.get() && jitterBuffer.size < 2) {
                delay(15)
            }

            while (running.get()) {
                val entry = jitterBuffer.pollFirstEntry()
                if (entry == null) {
                    delay(10)
                    continue
                }
                val frame = entry.value
                val samples = frame.size.coerceAtMost(pcmOut.size)
                if (payloadType == 8) {
                    G711Codec.decodeAlawToPcm(frame, 0, samples, pcmOut)
                } else {
                    G711Codec.decodeUlawToPcm(frame, 0, samples, pcmOut)
                }
                track.write(pcmOut, 0, samples)
            }
        } catch (_: Throwable) {
        } finally {
            runCatching {
                track?.stop()
                track?.release()
            }
        }
    }

    private fun buildRtpPacket(
        pt: Int,
        marker: Boolean,
        seq: Int,
        timestamp: Int,
        payload: ByteArray,
        payloadLength: Int
    ): ByteArray {
        val packet = ByteArray(12 + payloadLength)
        packet[0] = 0x80.toByte() // V=2, P=0, X=0, CC=0
        packet[1] = ((if (marker) 0x80 else 0x00) or (pt and 0x7F)).toByte()
        packet[2] = ((seq ushr 8) and 0xFF).toByte()
        packet[3] = (seq and 0xFF).toByte()
        packet[4] = ((timestamp ushr 24) and 0xFF).toByte()
        packet[5] = ((timestamp ushr 16) and 0xFF).toByte()
        packet[6] = ((timestamp ushr 8) and 0xFF).toByte()
        packet[7] = (timestamp and 0xFF).toByte()
        packet[8] = ((ssrc ushr 24) and 0xFF).toByte()
        packet[9] = ((ssrc ushr 16) and 0xFF).toByte()
        packet[10] = ((ssrc ushr 8) and 0xFF).toByte()
        packet[11] = (ssrc and 0xFF).toByte()
        System.arraycopy(payload, 0, packet, 12, payloadLength)
        return packet
    }

    private fun stopMediaLoopsOnly() {
        running.set(false)
        jitterBuffer.clear()
        scope?.cancel()
        scope = null
    }

    private fun closeSocketOnly() {
        runCatching { rtpSocket?.close() }
        rtpSocket = null
    }

    fun stop() {
        stopMediaLoopsOnly()
        closeSocketOnly()
        muted.set(false)
        onHold.set(false)
    }
}
