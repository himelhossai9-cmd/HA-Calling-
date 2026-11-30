package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CallMode
import com.example.model.SimSlotInfo
import com.example.model.SipRegistrationState
import com.example.service.NetworkSnapshot
import com.example.ui.PermissionStatusSnapshot
import com.example.ui.theme.LocalTelecomColors

@Composable
fun SipRegistrationPill(
    state: SipRegistrationState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val telecom = LocalTelecomColors.current
    val (bg, fg, label, icon) = when (state) {
        is SipRegistrationState.Registered -> Quad(
            telecom.sipContainer,
            telecom.sipAccent,
            "SIP Ready • ${state.rttMs}ms",
            Icons.Filled.CheckCircle
        )
        is SipRegistrationState.Registering -> Quad(
            telecom.warningContainer,
            telecom.warning,
            "Registering...",
            Icons.Filled.Sync
        )
        is SipRegistrationState.Reconnecting -> Quad(
            telecom.warningContainer,
            telecom.warning,
            "Recovering SIP...",
            Icons.Filled.Sync
        )
        is SipRegistrationState.Error -> Quad(
            telecom.callEndContainer,
            telecom.callEnd,
            if (state.sipCode > 0) "SIP ${state.sipCode}" else "SIP Error",
            Icons.Filled.ErrorOutline
        )
        is SipRegistrationState.Unregistered -> Quad(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "SIP Offline",
            Icons.Filled.PhoneInTalk
        )
    }

    Surface(
        onClick = onClick,
        color = bg,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f)),
        modifier = modifier.testTag("sip_status_pill")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun NetworkStatusChip(
    snapshot: NetworkSnapshot,
    modifier: Modifier = Modifier
) {
    val telecom = LocalTelecomColors.current
    val icon = when {
        !snapshot.isConnected -> Icons.Filled.WifiOff
        snapshot.transportLabel == "Wi-Fi" -> Icons.Filled.Wifi
        else -> Icons.Filled.CellTower
    }
    val tint = if (snapshot.isConnected) telecom.simAccent else telecom.callEnd

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(50),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = snapshot.transportLabel,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = snapshot.transportLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
fun CallModeToggleBar(
    selectedMode: CallMode,
    onModeSelected: (CallMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val telecom = LocalTelecomColors.current

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ModeSegmentButton(
                title = "SIM Call",
                subtitle = "Native GSM",
                icon = Icons.Filled.SimCard,
                selected = selectedMode == CallMode.SIM,
                accentColor = telecom.simAccent,
                containerColor = telecom.simContainer,
                onClick = { onModeSelected(CallMode.SIM) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("mode_sim_button")
            )
            ModeSegmentButton(
                title = "SIP VoIP",
                subtitle = "Encrypted HD",
                icon = Icons.Filled.PhoneInTalk,
                selected = selectedMode == CallMode.SIP,
                accentColor = telecom.sipAccent,
                containerColor = telecom.sipContainer,
                onClick = { onModeSelected(CallMode.SIP) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("mode_sip_button")
            )
        }
    }
}

@Composable
private fun ModeSegmentButton(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    accentColor: Color,
    containerColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (selected) containerColor else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "mode_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "mode_fg"
    )

    Surface(
        color = bg,
        shape = RoundedCornerShape(12.dp),
        border = if (selected) BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)) else null,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = fg,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = fg,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = fg.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
fun SimSlotSelectorRow(
    slots: List<SimSlotInfo>,
    selectedSlot: SimSlotInfo?,
    hasPhoneStatePermission: Boolean,
    onSelectSlot: (SimSlotInfo) -> Unit,
    onRequestPhonePermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val telecom = LocalTelecomColors.current
    if (!hasPhoneStatePermission) {
        Surface(
            color = telecom.warningContainer.copy(alpha = 0.7f),
            shape = RoundedCornerShape(12.dp),
            modifier = modifier
                .fillMaxWidth()
                .clickable(onClick = onRequestPhonePermission)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.SimCard,
                    contentDescription = "SIM Permission",
                    tint = telecom.warning,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Grant Phone permission to select SIM 1 / SIM 2 (Teletalk, etc.)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Allow",
                    style = MaterialTheme.typography.labelLarge,
                    color = telecom.warning
                )
            }
        }
        return
    }

    if (slots.isEmpty()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(12.dp),
            modifier = modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.SimCard,
                    contentDescription = "No SIM",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "System default SIM dialer active (no dual-SIM slots reported)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        slots.forEach { slot ->
            val isSelected = slot.subscriptionId == selectedSlot?.subscriptionId
            Surface(
                onClick = { onSelectSlot(slot) },
                color = if (isSelected) telecom.simContainer else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.dp,
                    if (isSelected) telecom.simAccent else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                ),
                modifier = Modifier.testTag("sim_slot_${slot.slotIndex + 1}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) telecom.simAccent else MaterialTheme.colorScheme.outline)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = slot.shortSummary,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) telecom.simAccent else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun PermissionHealthBanner(
    permissions: PermissionStatusSnapshot,
    callMode: CallMode,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val telecom = LocalTelecomColors.current
    val needsBanner = when (callMode) {
        CallMode.SIM -> permissions.missingCriticalForSim
        CallMode.SIP -> permissions.missingCriticalForSip
    }
    if (!needsBanner) return

    val message = if (callMode == CallMode.SIM) {
        "Enable Phone & Call permissions for instant SIM 1 / SIM 2 calling."
    } else {
        "Enable Microphone & Notification permissions for clear, drop-free SIP VoIP calls."
    }

    Surface(
        color = telecom.warningContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, telecom.warning.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = "Permissions needed",
                tint = telecom.warning,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = onRequestPermissions,
                border = BorderStroke(1.dp, telecom.warning),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = telecom.warning),
                modifier = Modifier.height(36.dp)
            ) {
                Text("Grant", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
