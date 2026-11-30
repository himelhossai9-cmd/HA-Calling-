package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.StunTestResult
import com.example.ui.theme.LocalTelecomColors

@Composable
fun DiagnosticsScreen(
    defaultStunServer: String,
    stunResult: StunTestResult?,
    isTestingStun: Boolean,
    onRunStunTest: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val telecom = LocalTelecomColors.current
    var stunInput by remember { mutableStateOf(defaultStunServer.ifBlank { "stun.l.google.com:19302" }) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("diagnostics_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "NAT & Network Diagnostics",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            // Live STUN Test Card
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, telecom.sipAccent.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Radar, contentDescription = null, tint = telecom.sipAccent)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Live STUN NAT Traversal Probe",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    OutlinedTextField(
                        value = stunInput,
                        onValueChange = { stunInput = it },
                        label = { Text("STUN Server (host:port)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onRunStunTest(stunInput) },
                        enabled = !isTestingStun,
                        modifier = Modifier.fillMaxWidth().testTag("run_stun_test_button")
                    ) {
                        if (isTestingStun) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Probing STUN...")
                        } else {
                            Icon(Icons.Filled.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Run STUN NAT Test")
                        }
                    }

                    if (stunResult != null) {
                        Surface(
                            color = if (stunResult.success) telecom.simContainer else telecom.callEndContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (stunResult.success) "STUN Binding Succeeded (${stunResult.latencyMs}ms)" else "STUN Probe Failed",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (stunResult.success) telecom.simAccent else telecom.callEnd
                                )
                                Text("Local Socket: ${stunResult.localAddress}", style = MaterialTheme.typography.labelMedium)
                                if (stunResult.mappedPublicIp != null) {
                                    Text(
                                        "Public NAT Mapping: ${stunResult.mappedPublicIp}:${stunResult.mappedPublicPort}",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                Text(stunResult.natNote, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            // Practical Troubleshooting Notes
            TroubleshootingNoteCard(
                title = "1. Carrier Data (Teletalk / CGNAT) & UDP Timeouts",
                body = "Mobile carriers aggressively close idle UDP NAT bindings after 30–60 seconds. Set NAT Keep-Alive to 20–25s in your SIP account. HA Calling also sets rport in Via headers and sends RTP hole-punch packets on call start. If one-way audio persists on CGNAT, switch SIP Transport to TCP or TLS (5061) and configure a TURN server."
            )
            TroubleshootingNoteCard(
                title = "2. Router SIP ALG & Firewall Blocking",
                body = "Home/office routers with 'SIP ALG' enabled often corrupt Contact/SDP IP headers, causing 408 Timeout or silent audio. Disable SIP ALG on the router, or use TLS transport on port 5061 (or a non-5060 port on your SIP registrar) so routers cannot inspect or mangle SIP packets."
            )
            TroubleshootingNoteCard(
                title = "3. Wi-Fi to Mobile Data Handoff Recovery",
                body = "HA Calling listens to ConnectivityManager network callbacks. When switching between Wi-Fi and Teletalk Mobile Data, the SIP engine re-runs STUN discovery, re-REGISTERs on the new IP, and issues an automatic re-INVITE to keep an active VoIP call connected without dropping."
            )
            TroubleshootingNoteCard(
                title = "4. Android Doze & OEM Battery Killers",
                body = "During active SIP calls, SipCallService runs as a phoneCall|microphone Foreground Service holding PARTIAL_WAKE_LOCK and WifiLock. For 24/7 incoming VoIP reliability on Xiaomi/Samsung/OnePlus/Vivo devices, tap 'Battery Settings' in Accounts and set HA Calling to Unrestricted."
            )
        }
    }
}

@Composable
private fun TroubleshootingNoteCard(title: String, body: String) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
