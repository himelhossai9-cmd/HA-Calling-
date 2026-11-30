package com.example.model

enum class CallMode {
    SIM,
    SIP
}

enum class CallDirection {
    OUTGOING,
    INCOMING,
    MISSED
}

enum class CallStatus {
    COMPLETED,
    NO_ANSWER,
    BUSY,
    FAILED,
    CANCELLED,
    PLACED_SIM
}

enum class AudioRoute(val label: String) {
    EARPIECE("Earpiece"),
    SPEAKER("Speaker"),
    BLUETOOTH("Bluetooth"),
    WIRED_HEADSET("Headset")
}

enum class QualityLevel(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    POOR("Poor")
}

data class NetworkQuality(
    val level: QualityLevel = QualityLevel.GOOD,
    val rttMs: Int = 0,
    val jitterMs: Int = 0,
    val packetLossPct: Float = 0f,
    val codec: String = "PCMU/8k",
    val networkType: String = "Checking..."
)

data class SimSlotInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val phoneNumber: String?,
    val phoneAccountId: String?
) {
    val slotLabel: String get() = "SIM ${slotIndex + 1}"
    val shortSummary: String get() = "$slotLabel • ${carrierName.ifBlank { displayName }}"
}

data class ContactItem(
    val id: String,
    val name: String,
    val phoneNumber: String,
    val sipUri: String? = null,
    val label: String = "Mobile",
    val isFavorite: Boolean = false,
    val isLocalQuickContact: Boolean = false
)

data class CallLogDisplayItem(
    val id: Long,
    val remoteAddress: String,
    val remoteName: String?,
    val mode: CallMode,
    val direction: CallDirection,
    val status: CallStatus,
    val statusDetail: String,
    val simSlotLabel: String?,
    val sipAccountLabel: String?,
    val durationSeconds: Long,
    val timestampMs: Long
)
