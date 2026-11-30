package com.example.sip

import java.security.MessageDigest
import java.util.UUID

data class DigestChallenge(
    val scheme: String,
    val realm: String,
    val nonce: String,
    val qop: String?,
    val opaque: String?,
    val algorithm: String,
    val isProxy: Boolean
)

/**
 * RFC 2617 / RFC 7616 SIP Digest Authentication (MD5 & SHA-256).
 */
object DigestAuth {

    fun parseChallenge(headerValue: String, isProxy: Boolean): DigestChallenge? {
        val trimmed = headerValue.trim()
        if (!trimmed.startsWith("Digest", ignoreCase = true)) return null
        val paramsPart = trimmed.substringAfter(" ", "").trim()
        val params = parseQuotedParams(paramsPart)
        val realm = params["realm"] ?: return null
        val nonce = params["nonce"] ?: return null
        return DigestChallenge(
            scheme = "Digest",
            realm = realm,
            nonce = nonce,
            qop = params["qop"],
            opaque = params["opaque"],
            algorithm = params["algorithm"] ?: "MD5",
            isProxy = isProxy
        )
    }

    fun buildAuthorizationHeader(
        challenge: DigestChallenge,
        username: String,
        password: String,
        method: String,
        digestUri: String,
        ncCount: Int = 1
    ): String {
        val algoNormalized = challenge.algorithm.uppercase()
        val digestAlgo = when {
            algoNormalized.startsWith("SHA-256") -> "SHA-256"
            else -> "MD5"
        }

        val ha1 = hashHex("$username:${challenge.realm}:$password", digestAlgo)
        val ha2 = hashHex("$method:$digestUri", digestAlgo)

        val qopOptions = challenge.qop?.split(",")?.map { it.trim().lowercase() }.orEmpty()
        val useQopAuth = qopOptions.contains("auth")
        val nc = ncCount.toString(16).padStart(8, '0')
        val cnonce = UUID.randomUUID().toString().replace("-", "").take(16)

        val response = if (useQopAuth) {
            hashHex("$ha1:${challenge.nonce}:$nc:$cnonce:auth:$ha2", digestAlgo)
        } else {
            hashHex("$ha1:${challenge.nonce}:$ha2", digestAlgo)
        }

        val sb = StringBuilder()
        sb.append("Digest username=\"$username\", ")
        sb.append("realm=\"${challenge.realm}\", ")
        sb.append("nonce=\"${challenge.nonce}\", ")
        sb.append("uri=\"$digestUri\", ")
        sb.append("algorithm=${challenge.algorithm}, ")
        if (useQopAuth) {
            sb.append("qop=auth, nc=$nc, cnonce=\"$cnonce\", ")
        }
        challenge.opaque?.let {
            sb.append("opaque=\"$it\", ")
        }
        sb.append("response=\"$response\"")
        return sb.toString()
    }

    private fun parseQuotedParams(input: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val regex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|([^,\s]+))""")
        regex.findAll(input).forEach { match ->
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2].ifEmpty { match.groupValues[3] }
            result[key] = value
        }
        return result
    }

    private fun hashHex(input: String, algorithm: String): String {
        val md = MessageDigest.getInstance(algorithm)
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
