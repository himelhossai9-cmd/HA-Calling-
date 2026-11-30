package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CallMode
import com.example.model.SimSlotInfo
import com.example.model.SipAccount
import com.example.model.SipRegistrationState
import com.example.service.NetworkSnapshot
import com.example.ui.PermissionStatusSnapshot
import com.example.ui.components.CallModeToggleBar
import com.example.ui.components.NetworkStatusChip
import com.example.ui.components.PermissionHealthBanner
import com.example.ui.components.SimSlotSelectorRow
import com.example.ui.components.SipRegistrationPill
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelecomColors
import com.example.ui.theme.SpaceGroteskFontFamily

private data class DialKey(val digit: String, val letters: String, val longPressDigit: String? = null)

private val DIALPAD_ROWS = listOf(
    listOf(DialKey("1", ""), DialKey("2", "ABC"), DialKey("3", "DEF")),
    listOf(DialKey("4", "GHI"), DialKey("5", "JKL"), DialKey("6", "MNO")),
    listOf(DialKey("7", "PQRS"), DialKey("8", "TUV"), DialKey("9", "WXYZ")),
    listOf(DialKey("*", ""), DialKey("0", "+", longPressDigit = "+"), DialKey("#", ""))
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialerScreen(
    dialInput: String,
    callMode: CallMode,
    simSlots: List<SimSlotInfo>,
    selectedSimSlot: SimSlotInfo?,
    activeSipAccount: SipAccount?,
    sipRegistrationState: SipRegistrationState,
    networkSnapshot: NetworkSnapshot,
    permissions: PermissionStatusSnapshot,
    onDialInputChange: (String) -> Unit,
    onAppendDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onClearInput: () -> Unit,
    onCallModeChange: (CallMode) -> Unit,
    onSelectSimSlot: (SimSlotInfo) -> Unit,
    onPlaceCall: () -> Unit,
    onOpenAccounts: () -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val telecom = LocalTelecomColors.current
    val haptics = LocalHapticFeedback.current
    var uriTextKeyboardMode by rememberSaveable { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Status Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "HA Calling",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NetworkStatusChip(snapshot = networkSnapshot)
                    SipRegistrationPill(
                        state = sipRegistrationState,
                        onClick = onOpenAccounts
                    )
                }
            }

            // Dual Calling Mode Switcher
            CallModeToggleBar(
                selectedMode = callMode,
                onModeSelected = onCallModeChange
            )

            // Context Strip: SIM Selector or Active SIP Account Card
            if (callMode == CallMode.SIM) {
                SimSlotSelectorRow(
                    slots = simSlots,
                    selectedSlot = selectedSimSlot,
                    hasPhoneStatePermission = permissions.readPhoneStateGranted,
                    onSelectSlot = onSelectSimSlot,
                    onRequestPhonePermission = onRequestPermissions
                )
            } else {
                Surface(
                    onClick = onOpenAccounts,
                    color = telecom.sipContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, telecom.sipAccent.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SettingsEthernet,
                            contentDescription = "SIP Account",
                            tint = telecom.sipAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (activeSipAccount != null) {
                                "${activeSipAccount.label} • ${activeSipAccount.sipUri} (${activeSipAccount.transport.protocolName})"
                            } else {
                                "No SIP account configured — Tap to login"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (activeSipAccount != null) "Switch" else "Setup",
                            style = MaterialTheme.typography.labelLarge,
                            color = telecom.sipAccent
                        )
                    }
                }
            }

            PermissionHealthBanner(
                permissions = permissions,
                callMode = callMode,
                onRequestPermissions = onRequestPermissions
            )

            // Dial Input Display Card
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(
                            onClick = { uriTextKeyboardMode = !uriTextKeyboardMode },
                            modifier = Modifier.testTag("toggle_uri_keyboard")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Keyboard,
                                contentDescription = "Toggle SIP URI keyboard",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (uriTextKeyboardMode) "Use Keypad" else "Type SIP URI / Text",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        if (dialInput.isNotEmpty()) {
                            TextButton(onClick = onClearInput) {
                                Text("Clear", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    if (uriTextKeyboardMode) {
                        OutlinedTextField(
                            value = dialInput,
                            onValueChange = onDialInputChange,
                            placeholder = {
                                Text(
                                    "e.g. 1002 or sip:alice@domain.com",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = JetBrainsMonoFontFamily
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = if (callMode == CallMode.SIP) telecom.sipAccent else telecom.simAccent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dial_uri_textfield")
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = dialInput.ifEmpty {
                                    if (callMode == CallMode.SIM) "Enter phone number" else "Extension or SIP number"
                                },
                                fontFamily = if (dialInput.contains("@")) JetBrainsMonoFontFamily else SpaceGroteskFontFamily,
                                fontSize = when {
                                    dialInput.isEmpty() -> 18.sp
                                    dialInput.length > 15 -> 22.sp
                                    else -> 30.sp
                                },
                                fontWeight = if (dialInput.isEmpty()) FontWeight.Normal else FontWeight.Bold,
                                color = if (dialInput.isEmpty()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("dial_display_text")
                            )

                            if (dialInput.isNotEmpty()) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .combinedClickable(
                                            onClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onBackspace()
                                            },
                                            onLongClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onClearInput()
                                            }
                                        )
                                        .testTag("dial_backspace_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                                        contentDescription = "Backspace",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Keypad Grid
            if (!uriTextKeyboardMode) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    DIALPAD_ROWS.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { key ->
                                DialKeyButton(
                                    key = key,
                                    onTap = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onAppendDigit(key.digit)
                                    },
                                    onLongTap = key.longPressDigit?.let { plus ->
                                        {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onAppendDigit(plus)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // Primary Call CTA + Seamless Mode Switch
            val ctaColor = if (callMode == CallMode.SIM) telecom.simAccent else telecom.sipAccent
            val ctaContentColor = if (callMode == CallMode.SIM) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary
            val ctaLabel = if (callMode == CallMode.SIM) {
                selectedSimSlot?.let { "Call via ${it.shortSummary}" } ?: "Call via SIM"
            } else {
                activeSipAccount?.let { "Call via SIP (${it.label})" } ?: "Call via SIP VoIP"
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onPlaceCall,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ctaColor,
                        contentColor = ctaContentColor
                    ),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .testTag("place_call_button")
                ) {
                    Icon(
                        imageVector = if (callMode == CallMode.SIM) Icons.Filled.Call else Icons.Filled.PhoneInTalk,
                        contentDescription = ctaLabel,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = ctaLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    onClick = {
                        onCallModeChange(if (callMode == CallMode.SIM) CallMode.SIP else CallMode.SIM)
                    },
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .size(58.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("quick_swap_mode_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.SwapHoriz,
                            contentDescription = "Switch SIM or SIP mode",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialKeyButton(
    key: DialKey,
    onTap: () -> Unit,
    onLongTap: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
        tonalElevation = 2.dp,
        modifier = modifier
            .height(64.dp)
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongTap
            )
            .testTag("dial_key_${key.digit}")
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            Text(
                text = key.digit,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (key.letters.isNotEmpty()) {
                Text(
                    text = key.letters,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp
                )
            }
        }
    }
}
