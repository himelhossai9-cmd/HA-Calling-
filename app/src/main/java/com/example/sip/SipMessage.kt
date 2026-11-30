package com.example.sip

import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * RFC 3261 SIP Message parser and serializer.
 * Supports both Request and Response messages, folded headers, compact header names,
 * Via rport/received parameters, and Content-Length framing for TCP/TLS streams.
 */
data class SipMessage(
    val isRequest: Boolean,
    val method: String = "",
    val requestUri: String = "",
    val statusCode: Int = 0,
    val reasonPhrase: String = "",
    val headers: MutableList<Pair<String, String>> = mutableListOf(),
    val body: String = ""
) {
    fun getHeader(name: String): String? {
        val canonical = canonicalName(name)
        return headers.firstOrNull { canonicalName(it.first).equals(canonical, ignoreCase = true) }?.second
    }

    fun getHeaders(name: String): List<String> {
        val canonical = canonicalName(name)
        return headers.filter { canonicalName(it.first).equals(canonical, ignoreCase = true) }.map { it.second }
    }

    fun addHeader(name: String, value: String): SipMessage {
        headers.add(name to value)
        return this
    }

    fun setHeader(name: String, value: String): SipMessage {
        val canonical = canonicalName(name)
        headers.removeAll { canonicalName(it.first).equals(canonical, ignoreCase = true) }
        headers.add(name to value)
        return this
    }

    val callId: String get() = getHeader("Call-ID").orEmpty().trim()

    val cseqNumber: Int
        get() = getHeader("CSeq")?.trim()?.substringBefore(" ")?.toIntOrNull() ?: 0

    val cseqMethod: String
        get() = getHeader("CSeq")?.trim()?.substringAfter(" ", "")?.trim().orEmpty()

    val fromHeader: String get() = getHeader("From").orEmpty()
    val toHeader: String get() = getHeader("To").orEmpty()
    val contactHeader: String get() = getHeader("Contact").orEmpty()

    fun extractTag(headerValue: String): String? {
        val match = Regex(";\\s*tag=([^;\\s>]+)", RegexOption.IGNORE_CASE).find(headerValue)
        return match?.groupValues?.getOrNull(1)
    }

    fun extractViaReceived(): String? {
        val via = getHeader("Via") ?: return null
        return Regex(";\\s*received=([^;\\s]+)", RegexOption.IGNORE_CASE)
            .find(via)?.groupValues?.getOrNull(1)
    }

    fun extractViaRport(): Int? {
        val via = getHeader("Via") ?: return null
        return Regex(";\\s*rport=(\\d+)", RegexOption.IGNORE_CASE)
            .find(via)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    fun extractContactExpires(): Int? {
        val contact = getHeader("Contact")
        if (contact != null) {
            val match = Regex(";\\s*expires=(\\d+)", RegexOption.IGNORE_CASE).find(contact)
            if (match != null) return match.groupValues[1].toIntOrNull()
        }
        return getHeader("Expires")?.trim()?.toIntOrNull()
    }

    fun serialize(): ByteArray {
        val sb = StringBuilder()
        if (isRequest) {
            sb.append("$method $requestUri SIP/2.0\r\n")
        } else {
            sb.append("SIP/2.0 $statusCode $reasonPhrase\r\n")
        }
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        var hasContentLength = false
        for ((k, v) in headers) {
            if (canonicalName(k).equals("Content-Length", ignoreCase = true)) {
                hasContentLength = true
                sb.append("Content-Length: ${bodyBytes.size}\r\n")
            } else {
                sb.append("$k: $v\r\n")
            }
        }
        if (!hasContentLength) {
            sb.append("Content-Length: ${bodyBytes.size}\r\n")
        }
        sb.append("\r\n")
        val headerBytes = sb.toString().toByteArray(StandardCharsets.UTF_8)
        return headerBytes + bodyBytes
    }

    companion object {
        private val COMPACT_MAP = mapOf(
            "v" to "Via",
            "f" to "From",
            "t" to "To",
            "i" to "Call-ID",
            "m" to "Contact",
            "c" to "Content-Type",
            "l" to "Content-Length",
            "e" to "Content-Encoding",
            "s" to "Subject",
            "k" to "Supported"
        )

        fun canonicalName(name: String): String {
            val trimmed = name.trim()
            return COMPACT_MAP[trimmed.lowercase()] ?: trimmed
        }

        fun parse(rawBytes: ByteArray, length: Int = rawBytes.size): SipMessage? {
            if (length <= 4) return null
            val raw = String(rawBytes, 0, length, StandardCharsets.UTF_8)
            if (raw.isBlank()) return null

            val separatorIdx = raw.indexOf("\r\n\r\n")
            val altSeparatorIdx = if (separatorIdx >= 0) separatorIdx else raw.indexOf("\n\n")
            val sepLen = if (separatorIdx >= 0) 4 else 2

            val headerBlock = if (altSeparatorIdx >= 0) raw.substring(0, altSeparatorIdx) else raw
            val body = if (altSeparatorIdx >= 0 && altSeparatorIdx + sepLen < raw.length) {
                raw.substring(altSeparatorIdx + sepLen)
            } else {
                ""
            }

            val rawLines = headerBlock.split(Regex("\r?\n"))
            if (rawLines.isEmpty()) return null
            val startLine = rawLines.first().trim()
            if (startLine.isEmpty()) return null

            val headers = mutableListOf<Pair<String, String>>()
            for (i in 1 until rawLines.size) {
                val line = rawLines[i]
                if (line.isBlank()) continue
                if ((line.startsWith(" ") || line.startsWith("\t")) && headers.isNotEmpty()) {
                    val last = headers.removeAt(headers.lastIndex)
                    headers.add(last.first to "${last.second} ${line.trim()}")
                } else {
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val key = canonicalName(line.substring(0, colon))
                        val value = line.substring(colon + 1).trim()
                        headers.add(key to value)
                    }
                }
            }

            return if (startLine.startsWith("SIP/2.0", ignoreCase = true)) {
                val parts = startLine.split(" ", limit = 3)
                val code = parts.getOrNull(1)?.toIntOrNull() ?: return null
                val reason = parts.getOrNull(2)?.trim().orEmpty()
                SipMessage(
                    isRequest = false,
                    statusCode = code,
                    reasonPhrase = reason,
                    headers = headers,
                    body = body
                )
            } else {
                val parts = startLine.split(" ", limit = 3)
                val method = parts.getOrNull(0)?.trim().orEmpty()
                val uri = parts.getOrNull(1)?.trim().orEmpty()
                if (method.isEmpty() || uri.isEmpty()) return null
                SipMessage(
                    isRequest = true,
                    method = method,
                    requestUri = uri,
                    headers = headers,
                    body = body
                )
            }
        }

        /**
         * Reads one complete SIP message from a TCP/TLS InputStream using Content-Length framing.
         * Discards CRLF keep-alive pings cleanly.
         */
        fun readFromStream(input: InputStream): SipMessage? {
            val headerBytes = ArrayList<Byte>(1024)
            var matched = 0
            while (true) {
                val b = input.read()
                if (b == -1) return null
                // Skip leading CR/LF keep-alive bytes before start line
                if (headerBytes.isEmpty() && (b == '\r'.code || b == '\n'.code)) {
                    continue
                }
                headerBytes.add(b.toByte())
                matched = when {
                    matched == 0 && b == '\r'.code -> 1
                    matched == 1 && b == '\n'.code -> 2
                    matched == 2 && b == '\r'.code -> 3
                    matched == 3 && b == '\n'.code -> 4
                    b == '\r'.code -> 1
                    else -> 0
                }
                if (matched == 4) break
                if (headerBytes.size > 65536) return null
            }

            val headerStr = String(headerBytes.toByteArray(), StandardCharsets.UTF_8)
            val parsedHeaderOnly = parse(headerBytes.toByteArray(), headerBytes.size) ?: return null
            val contentLength = parsedHeaderOnly.getHeader("Content-Length")?.trim()?.toIntOrNull() ?: 0
            if (contentLength <= 0) return parsedHeaderOnly

            val bodyBuf = ByteArray(contentLength)
            var readTotal = 0
            while (readTotal < contentLength) {
                val r = input.read(bodyBuf, readTotal, contentLength - readTotal)
                if (r == -1) break
                readTotal += r
            }
            val bodyStr = String(bodyBuf, 0, readTotal, StandardCharsets.UTF_8)
            return parsedHeaderOnly.copy(body = bodyStr)
        }
    }
}
