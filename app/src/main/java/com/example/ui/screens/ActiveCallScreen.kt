package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ActiveCallState
import com.example.model.AudioRoute
import com.example.model.QualityLevel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelecomColors
import com.example.ui.theme.SpaceGroteskFontFamily

@Composable
fun ActiveCallScreen(
    callState: ActiveCallState,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onHangUp: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleHold: () -> Unit,
    onSelectAudioRoute: (AudioRoute) -> Unit,
    onSendDtmf: (Char) -> Unit,
    onDismissEnded: () -> Unit,
    onRedialViaSim: (remoteUri: String, displayName: String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val telecom = LocalTelecomColors.current
    var showDtmfPad by remember { mutableStateOf(false) }

    val pulseTransition = rememberInfiniteTransition(label = "call_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val info = when (callState) {
        is ActiveCallState.Connecting -> callState.info
        is ActiveCallState.Ringing -> callState.info
        is ActiveCallState.Connected -> callState.info
        is ActiveCallState.Reconnecting -> callState.info
        is ActiveCallState.Ended -> callState.info
        is ActiveCallState.Idle -> return
    }

    val statusText = when (callState) {
        is ActiveCallState.Connecting -> "Connecting (${info.transport.protocolName})..."
        is ActiveCallState.Ringing -> if (callState.isIncoming) "Incoming SIP VoIP Call" else "Ringing..."
        is ActiveCallState.Connected -> if (callState.isOnHold) "On Hold" else "Connected • HD Voice"
        is ActiveCallState.Reconnecting -> callState.reason
        is ActiveCallState.Ended -> callState.reason
        ActiveCallState.Idle -> ""
    }

    val statusColor = when (callState) {
        is ActiveCallState.Connected -> if (callState.isOnHold) telecom.warning else telecom.simAccent
        is ActiveCallState.Reconnecting, is ActiveCallState.Ringing -> telecom.warning
        is ActiveCallState.Ended -> telecom.callEnd
        else -> telecom.sipAccent
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF06101B),
                        Color(0xFF0C1D2E),
                        Color(0xFF07111C)
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 500.dp)
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Identity & Status Block
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = statusColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "${info.accountLabel} • ${info.transport.protocolName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Spacer(Modifier.height(22.dp))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(96.dp)
                        .scale(if (callState is ActiveCallState.Ringing || callState is ActiveCallState.Connecting) pulseScale else 1f)
                        .clip(CircleShape)
                        .background(statusColor.copy(alpha = 0.16f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhoneInTalk,
                        contentDescription = "Active Call",
                        tint = statusColor,
                        modifier = Modifier.size(44.dp)
                    )
                }

                Spacer(Modifier.height(18.dp))

                Text(
                    text = info.remoteDisplayName ?: info.remoteUri
                        .removePrefix("sip:")
                        .removePrefix("sips:")
                        .substringBefore("@"),
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(4.dp))

                Text(
                    text = info.remoteUri,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 13.sp,
                    color = Color(0xFF94A3B8),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium,
                    color = statusColor
                )

                if (callState is ActiveCallState.Connected) {
                    Spacer(Modifier.height(8.dp))
                    val mins = callState.durationSec / 60
                    val secs = callState.durationSec % 60
                    Text(
                        text = "%02d:%02d".format(mins, secs),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.testTag("active_call_timer")
                    )

                    Spacer(Modifier.height(10.dp))

                    val q = callState.quality
                    val qColor = when (q.level) {
                        QualityLevel.EXCELLENT, QualityLevel.GOOD -> telecom.simAccent
                        QualityLevel.FAIR -> telecom.warning
                        QualityLevel.POOR -> telecom.callEnd
                    }
                    Surface(
                        color = Color(0xFF13263A),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, qColor.copy(alpha = 0.4f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SignalCellularAlt,
                                contentDescription = "Network quality",
                                tint = qColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${q.level.label} • ${q.rttMs}ms • Jitter ${q.jitterMs}ms • ${"%.1f".format(q.packetLossPct)}% loss • ${q.codec} • ${q.networkType}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFE2E8F0)
                            )
                        }
                    }

                    if (callState.dtmfHistory.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "DTMF: ${callState.dtmfHistory}",
                            style = MaterialTheme.typography.labelMedium,
                            color = telecom.sipAccent
                        )
                    }
                }
            }

            // Expandable DTMF Pad
            AnimatedVisibility(visible = showDtmfPad && callState is ActiveCallState.Connected) {
                InCallDtmfPad(onDigit = onSendDtmf)
            }

            // Bottom Action Controls
            when (callState) {
                is ActiveCallState.Ringing -> {
                    if (callState.isIncoming) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                FloatingActionButton(
                                    onClick = onDecline,
                                    containerColor = telecom.callEnd,
                                    contentColor = Color.White,
                                    modifier = Modifier.size(72.dp).testTag("decline_call_button")
                                ) {
                                    Icon(Icons.Filled.CallEnd, contentDescription = "Decline", modifier = Modifier.size(30.dp))
                                }
                                Spacer(Modifier.height(8.dp))
                                Text("Decline", color = Color.White, style = MaterialTheme.typography.labelLarge)
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                FloatingActionButton(
                                    onClick = onAnswer,
                                    containerColor = telecom.simAccent,
                                    contentColor = Color.White,
                                    modifier = Modifier.size(72.dp).testTag("answer_call_button")
                                ) {
                                    Icon(Icons.Filled.Call, contentDescription = "Answer", modifier = Modifier.size(30.dp))
                                }
                                Spacer(Modifier.height(8.dp))
                                Text("Answer", color = Color.White, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    } else {
                        EndCallFab(onHangUp = onHangUp)
                    }
                }

                is ActiveCallState.Connected -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Control Grid Row 1
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            InCallToggleTile(
                                icon = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                                label = if (callState.isMuted) "Unmute" else "Mute",
                                active = callState.isMuted,
                                onClick = onToggleMute,
                                testTag = "incall_mute_button"
                            )
                            InCallToggleTile(
                                icon = Icons.Filled.Dialpad,
                                label = "Keypad",
                                active = showDtmfPad,
                                onClick = { showDtmfPad = !showDtmfPad },
                                testTag = "incall_keypad_button"
                            )
                            InCallToggleTile(
                                icon = Icons.Filled.VolumeUp,
                                label = "Speaker",
                                active = callState.audioRoute == AudioRoute.SPEAKER,
                                onClick = {
                                    val next = if (callState.audioRoute == AudioRoute.SPEAKER) {
                                        AudioRoute.EARPIECE
                                    } else {
                                        AudioRoute.SPEAKER
                                    }
                                    onSelectAudioRoute(next)
                                },
                                testTag = "incall_speaker_button"
                            )
                        }

                        // Control Grid Row 2
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            InCallToggleTile(
                                icon = if (callState.isOnHold) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                label = if (callState.isOnHold) "Resume" else "Hold",
                                active = callState.isOnHold,
                                onClick = onToggleHold,
                                testTag = "incall_hold_button"
                            )
                            InCallToggleTile(
                                icon = Icons.Filled.BluetoothAudio,
                                label = "Bluetooth",
                                active = callState.audioRoute == AudioRoute.BLUETOOTH,
                                enabled = callState.availableRoutes.contains(AudioRoute.BLUETOOTH),
                                onClick = {
                                    val next = if (callState.audioRoute == AudioRoute.BLUETOOTH) {
                                        AudioRoute.EARPIECE
                                    } else {
                                        AudioRoute.BLUETOOTH
                                    }
                                    onSelectAudioRoute(next)
                                },
                                testTag = "incall_bluetooth_button"
                            )
                            InCallToggleTile(
                                icon = Icons.Filled.Headset,
                                label = callState.audioRoute.label,
                                active = callState.audioRoute == AudioRoute.WIRED_HEADSET,
                                onClick = {
                                    val ordered = callState.availableRoutes.toList()
                                    val idx = ordered.indexOf(callState.audioRoute)
                                    val next = ordered[(idx + 1) % ordered.size]
                                    onSelectAudioRoute(next)
                                },
                                testTag = "incall_route_cycle_button"
                            )
                        }

                        EndCallFab(onHangUp = onHangUp)
                    }
                }

                is ActiveCallState.Ended -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Button(
                            onClick = { onRedialViaSim(info.remoteUri, info.remoteDisplayName) },
                            colors = ButtonDefaults.buttonColors(containerColor = telecom.simAccent),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("redial_via_sim_button")
                        ) {
                            Icon(Icons.Filled.SimCard, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Redial via SIM", style = MaterialTheme.typography.titleMedium)
                        }
                        OutlinedButton(
                            onClick = onDismissEnded,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("dismiss_ended_call_button")
                        ) {
                            Text("Close", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }

                else -> {
                    EndCallFab(onHangUp = onHangUp)
                }
            }
        }
    }
}

@Composable
private fun EndCallFab(onHangUp: () -> Unit) {
    val telecom = LocalTelecomColors.current
    FloatingActionButton(
        onClick = onHangUp,
        containerColor = telecom.callEnd,
        contentColor = Color.White,
        shape = CircleShape,
        modifier = Modifier
            .size(72.dp)
            .testTag("end_call_button")
    ) {
        Icon(
            imageVector = Icons.Filled.CallEnd,
            contentDescription = "End Call",
            modifier = Modifier.size(32.dp)
        )
    }
}

@Composable
private fun InCallToggleTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    testTag: String
) {
    val telecom = LocalTelecomColors.current
    val bg = when {
        !enabled -> Color(0xFF0E1B2A).copy(alpha = 0.5f)
        active -> telecom.sipAccent
        else -> Color(0xFF15283D)
    }
    val fg = when {
        !enabled -> Color(0xFF475569)
        active -> Color(0xFF002026)
        else -> Color.White
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(86.dp)
    ) {
        Surface(
            color = bg,
            shape = CircleShape,
            modifier = Modifier
                .size(60.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, onClick = onClick)
                .testTag(testTag)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = fg,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) Color(0xFFE2E8F0) else Color(0xFF64748B),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InCallDtmfPad(onDigit: (Char) -> Unit) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
        listOf('*', '0', '#')
    )
    Surface(
        color = Color(0xFF102235),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Color(0xFF28415C)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { ch ->
                        Surface(
                            onClick = { onDigit(ch) },
                            color = Color(0xFF1A324B),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("dtmf_key_$ch")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = ch.toString(),
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
