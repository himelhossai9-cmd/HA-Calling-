package com.example.sip

import com.example.model.StunTestResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * RFC 5389 STUN Binding Client over UDP.
 * Discovers external NAT-mapped public IP and port (XOR-MAPPED-ADDRESS / MAPPED-ADDRESS).
 */
object StunClient {

    private const val STUN_BINDING_REQUEST = 0x0001
    private const val STUN_BINDING_RESPONSE = 0x0101
    private const val STUN_MAGIC_COOKIE = 0x2112A442
    private const val ATTR_MAPPED_ADDRESS = 0x0001
    private const val ATTR_XOR_MAPPED_ADDRESS = 0x0020

    suspend fun discoverPublicAddress(
        stunServerSpec: String = "stun.l.google.com:19302",
        existingSocket: DatagramSocket? = null,
        timeoutMs: Int = 2200
    ): StunTestResult = withContext(Dispatchers.IO) {
        val localIp = getBestLocalIpv4Address()
        val cleanSpec = stunServerSpec.trim().ifBlank { "stun.l.google.com:19302" }
        val host = cleanSpec.substringBefore(":")
        val port = cleanSpec.substringAfter(":", "19302").toIntOrNull() ?: 19302

        val socket = existingSocket ?: DatagramSocket()
        val prevTimeout = socket.soTimeout
        val startNs = System.nanoTime()

        try {
            socket.soTimeout = timeoutMs
            val serverAddr = InetAddress.getByName(host)
            val txId = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val request = buildBindingRequest(txId)

            val packet = DatagramPacket(request, request.size, serverAddr, port)
            socket.send(packet)

            val respBuf = ByteArray(512)
            val respPacket = DatagramPacket(respBuf, respBuf.size)
            socket.receive(respPacket)

            val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val mapped = parseBindingResponse(respBuf, respPacket.length, txId)

            if (mapped != null) {
                val isBehindNat = mapped.first != localIp
                val natNote = if (isBehindNat) {
                    "NAT detected ($localIp -> ${mapped.first}:${mapped.second}). Keep-alive & rport active."
                } else {
                    "Direct public/un-NATed address (${mapped.first}:${mapped.second})."
                }
                StunTestResult(
                    success = true,
                    server = "$host:$port",
                    localAddress = "$localIp:${socket.localPort}",
                    mappedPublicIp = mapped.first,
                    mappedPublicPort = mapped.second,
                    latencyMs = latencyMs,
                    natNote = natNote
                )
            } else {
                StunTestResult(
                    success = false,
                    server = "$host:$port",
                    localAddress = "$localIp:${socket.localPort}",
                    mappedPublicIp = null,
                    mappedPublicPort = null,
                    latencyMs = latencyMs,
                    natNote = "STUN response missing mapped address attribute."
                )
            }
        } catch (t: Throwable) {
            val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            StunTestResult(
                success = false,
                server = "$host:$port",
                localAddress = "$localIp:${socket.localPort}",
                mappedPublicIp = null,
                mappedPublicPort = null,
                latencyMs = latencyMs,
                natNote = "STUN unreachable (${t.javaClass.simpleName}: ${t.message}). Using rport/local IP."
            )
        } finally {
            if (existingSocket == null) {
                runCatching { socket.close() }
            } else {
                runCatching { socket.soTimeout = prevTimeout }
            }
        }
    }

    fun buildBindingRequest(transactionId: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(20)
        buf.putShort(STUN_BINDING_REQUEST.toShort())
        buf.putShort(0) // length = 0
        buf.putInt(STUN_MAGIC_COOKIE)
        buf.put(transactionId, 0, 12)
        return buf.array()
    }

    fun parseBindingResponse(
        data: ByteArray,
        length: Int,
        expectedTxId: ByteArray? = null
    ): Pair<String, Int>? {
        if (length < 20) return null
        val buf = ByteBuffer.wrap(data, 0, length)
        val msgType = buf.short.toInt() and 0xFFFF
        if (msgType != STUN_BINDING_RESPONSE) return null
        val msgLen = buf.short.toInt() and 0xFFFF
        val magic = buf.int
        if (magic != STUN_MAGIC_COOKIE) return null

        val txId = ByteArray(12)
        buf.get(txId)
        if (expectedTxId != null && !txId.contentEquals(expectedTxId)) return null

        var fallbackMapped: Pair<String, Int>? = null
        val endOffset = (20 + msgLen).coerceAtMost(length)

        while (buf.position() + 4 <= endOffset) {
            val attrType = buf.short.toInt() and 0xFFFF
            val attrLen = buf.short.toInt() and 0xFFFF
            if (buf.position() + attrLen > endOffset) break

            val valueStart = buf.position()
            if ((attrType == ATTR_XOR_MAPPED_ADDRESS || attrType == ATTR_MAPPED_ADDRESS) && attrLen >= 8) {
                buf.get() // reserved
                val family = buf.get().toInt() and 0xFF
                val rawPort = buf.short.toInt() and 0xFFFF
                if (family == 0x01) { // IPv4
                    val addrBytes = ByteArray(4)
                    buf.get(addrBytes)
                    if (attrType == ATTR_XOR_MAPPED_ADDRESS) {
                        val port = rawPort xor (STUN_MAGIC_COOKIE ushr 16)
                        val magicBytes = ByteBuffer.allocate(4).putInt(STUN_MAGIC_COOKIE).array()
                        for (i in 0 until 4) {
                            addrBytes[i] = (addrBytes[i].toInt() xor magicBytes[i].toInt()).toByte()
                        }
                        val ip = InetAddress.getByAddress(addrBytes).hostAddress ?: continue
                        return ip to port
                    } else {
                        val ip = InetAddress.getByAddress(addrBytes).hostAddress ?: continue
                        fallbackMapped = ip to rawPort
                    }
                }
            }
            val paddedLen = (attrLen + 3) and 3.inv()
            val nextPos = (valueStart + paddedLen).coerceAtMost(endOffset)
            buf.position(nextPos)
        }
        return fallbackMapped
    }

    fun getBestLocalIpv4Address(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            var candidate: String? = null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                for (addr in intf.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        if (!host.startsWith("169.254.")) {
                            if (intf.name.startsWith("wlan") || intf.name.startsWith("eth")) {
                                return host
                            }
                            candidate = host
                        }
                    }
                }
            }
            if (candidate != null) return candidate
        } catch (_: Throwable) {
            // Fallback below
        }
        return "127.0.0.1"
    }
}
