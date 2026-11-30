package com.example.model

enum class SipTransport(val defaultPort: Int, val protocolName: String) {
    UDP(5060, "UDP"),
    TCP(5060, "TCP"),
    TLS(5061, "TLS")
}

data class SipAccount(
    val id: String,
    val label: String,
    val username: String,
    val authUsername: String = "",
    val domain: String,
    val port: Int = 5060,
    val outboundProxy: String = "",
    val transport: SipTransport = SipTransport.UDP,
    val stunServer: String = "stun.l.google.com:19302",
    val turnServer: String = "",
    val turnUsername: String = "",
    val keepAliveIntervalSec: Int = 25,
    val registerExpirySec: Int = 300,
    val isActive: Boolean = false
) {
    val sipUri: String get() = "sip:$username@$domain"
    val effectiveAuthUser: String get() = authUsername.ifBlank { username }
    val targetHost: String get() = outboundProxy.substringBefore(":").ifBlank { domain }
    val targetPort: Int
        get() {
            if (outboundProxy.contains(":")) {
                return outboundProxy.substringAfter(":").toIntOrNull() ?: port
            }
            return port
        }
}

sealed class SipRegistrationState {
    data object Unregistered : SipRegistrationState()
    data class Registering(val accountLabel: String) : SipRegistrationState()
    data class Registered(
        val accountId: String,
        val accountUri: String,
        val transport: SipTransport,
        val publicIp: String,
        val publicPort: Int,
        val rttMs: Int,
        val expiresAtMs: Long,
        val lastKeepAliveMs: Long
    ) : SipRegistrationState()

    data class Reconnecting(val reason: String) : SipRegistrationState()
    data class Error(val sipCode: Int, val message: String) : SipRegistrationState()
}

data class ActiveCallInfo(
    val callId: String,
    val remoteUri: String,
    val remoteDisplayName: String?,
    val accountLabel: String,
    val transport: SipTransport,
    val isIncoming: Boolean,
    val startedAtMs: Long
)

sealed class ActiveCallState {
    data object Idle : ActiveCallState()
    data class Connecting(val info: ActiveCallInfo) : ActiveCallState()
    data class Ringing(val info: ActiveCallInfo, val isIncoming: Boolean) : ActiveCallState()
    data class Connected(
        val info: ActiveCallInfo,
        val durationSec: Long,
        val isMuted: Boolean,
        val isOnHold: Boolean,
        val audioRoute: AudioRoute,
        val availableRoutes: Set<AudioRoute>,
        val quality: NetworkQuality,
        val dtmfHistory: String
    ) : ActiveCallState()

    data class Reconnecting(val info: ActiveCallInfo, val reason: String) : ActiveCallState()
    data class Ended(
        val info: ActiveCallInfo,
        val sipCode: Int,
        val reason: String,
        val durationSec: Long
    ) : ActiveCallState()
}

data class StunTestResult(
    val success: Boolean,
    val server: String,
    val localAddress: String,
    val mappedPublicIp: String?,
    val mappedPublicPort: Int?,
    val latencyMs: Long,
    val natNote: String
)
