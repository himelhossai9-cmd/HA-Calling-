package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.SipAccount
import com.example.model.SipRegistrationState
import com.example.model.SipTransport
import com.example.service.NetworkSnapshot
import com.example.ui.PermissionStatusSnapshot
import com.example.ui.theme.LocalTelecomColors

@Composable
fun AccountsScreen(
    accounts: List<SipAccount>,
    registrationState: SipRegistrationState,
    networkSnapshot: NetworkSnapshot,
    permissions: PermissionStatusSnapshot,
    getStoredPassword: (String) -> String,
    onSaveAccount: (SipAccount, sipPwd: String, turnPwd: String) -> Unit,
    onSwitchAccount: (SipAccount) -> Unit,
    onRegisterActive: () -> Unit,
    onUnregisterActive: () -> Unit,
    onDeleteAccount: (String) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val telecom = LocalTelecomColors.current
    var editingAccount by remember { mutableStateOf<SipAccount?>(null) }
    var showAccountEditor by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero VoIP Telemetry Banner
            item {
                VoipHeroTelemetryCard(
                    registrationState = registrationState,
                    networkSnapshot = networkSnapshot,
                    onRegister = onRegisterActive,
                    onUnregister = onUnregisterActive,
                    onOpenDiagnostics = onOpenDiagnostics
                )
            }

            // Accounts Section Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "SIP VoIP Accounts",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Protected by Android Keystore AES-256-GCM",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = {
                            editingAccount = null
                            showAccountEditor = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = telecom.sipAccent),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("add_sip_account_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Add SIP Account",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Add SIP")
                    }
                }
            }

            if (accounts.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(
                                text = "No SIP Credentials Configured",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Add your SIP Username/Extension, Password, Domain/Registrar, and Transport (UDP, TCP, or TLS) to place and receive HD VoIP calls alongside native SIM calling.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(accounts, key = { it.id }) { acct ->
                    SipAccountCard(
                        account = acct,
                        registrationState = registrationState,
                        onSelect = { onSwitchAccount(acct) },
                        onEdit = {
                            editingAccount = acct
                            showAccountEditor = true
                        },
                        onDelete = { onDeleteAccount(acct.id) }
                    )
                }
            }

            // Permissions & Anti-Disconnect Checklist
            item {
                PermissionsAndStabilityCard(
                    permissions = permissions,
                    onRequestPermissions = onRequestPermissions,
                    onOpenBatterySettings = onOpenBatterySettings,
                    onOpenDiagnostics = onOpenDiagnostics
                )
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showAccountEditor) {
        SipAccountEditorDialog(
            initial = editingAccount,
            initialPassword = editingAccount?.let { getStoredPassword(it.id) }.orEmpty(),
            onDismiss = { showAccountEditor = false },
            onSave = { acct, sipPwd, turnPwd ->
                onSaveAccount(acct, sipPwd, turnPwd)
                showAccountEditor = false
            }
        )
    }
}

@Composable
private fun VoipHeroTelemetryCard(
    registrationState: SipRegistrationState,
    networkSnapshot: NetworkSnapshot,
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    val telecom = LocalTelecomColors.current

    Surface(
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, telecom.sipAccent.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_voip_network_hero_1796058812167),
                contentDescription = "SIP VoIP Network Status Banner",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(22.dp))
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xCC07111C),
                                Color(0xE60B1B2B)
                            )
                        )
                    )
            )
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = "Keystore Secured",
                            tint = telecom.sipAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "SIP & NAT Engine",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                    }
                    Surface(
                        color = Color.White.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = networkSnapshot.transportLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                when (registrationState) {
                    is SipRegistrationState.Registered -> {
                        Text(
                            text = "REGISTERED • ${registrationState.accountUri}",
                            style = MaterialTheme.typography.labelLarge,
                            color = telecom.simAccent
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Public NAT: ${registrationState.publicIp}:${registrationState.publicPort} • ${registrationState.transport.protocolName} • RTT ${registrationState.rttMs}ms",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFCBD5E1)
                        )
                    }
                    is SipRegistrationState.Registering -> {
                        Text(
                            text = "REGISTERING ${registrationState.accountLabel}...",
                            style = MaterialTheme.typography.labelLarge,
                            color = telecom.warning
                        )
                    }
                    is SipRegistrationState.Reconnecting -> {
                        Text(
                            text = registrationState.reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = telecom.warning
                        )
                    }
                    is SipRegistrationState.Error -> {
                        Text(
                            text = registrationState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = telecom.callEnd
                        )
                    }
                    is SipRegistrationState.Unregistered -> {
                        Text(
                            text = "Unregistered — Add or connect a SIP account for incoming & outgoing VoIP calls.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFCBD5E1)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (registrationState is SipRegistrationState.Registered) {
                        OutlinedButton(
                            onClick = onUnregister,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                        ) {
                            Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Disconnect")
                        }
                    } else {
                        Button(
                            onClick = onRegister,
                            colors = ButtonDefaults.buttonColors(containerColor = telecom.sipAccent)
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Register")
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenDiagnostics,
                        border = BorderStroke(1.dp, telecom.sipAccent.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = telecom.sipAccent),
                        modifier = Modifier.testTag("open_diagnostics_button")
                    ) {
                        Icon(Icons.Filled.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("STUN & NAT Guide")
                    }
                }
            }
        }
    }
}

@Composable
private fun SipAccountCard(
    account: SipAccount,
    registrationState: SipRegistrationState,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val telecom = LocalTelecomColors.current
    val isRegistered = registrationState is SipRegistrationState.Registered &&
        registrationState.accountId == account.id

    Surface(
        onClick = onSelect,
        color = if (account.isActive) telecom.sipContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            width = if (account.isActive) 1.5.dp else 1.dp,
            color = if (account.isActive) telecom.sipAccent else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            Icon(
                imageVector = if (account.isActive) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                contentDescription = if (account.isActive) "Active account" else "Inactive account",
                tint = if (isRegistered) telecom.simAccent else if (account.isActive) telecom.sipAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = account.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${account.sipUri}:${account.port} (${account.transport.protocolName})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Keep-Alive ${account.keepAliveIntervalSec}s • STUN ${account.stunServer.ifBlank { "Off" }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit account")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete account")
            }
        }
    }
}

@Composable
private fun PermissionsAndStabilityCard(
    permissions: PermissionStatusSnapshot,
    onRequestPermissions: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    val telecom = LocalTelecomColors.current
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Permissions & Anti-Disconnect Guard",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            PermRow("CALL_PHONE (Direct SIM Calling)", permissions.callPhoneGranted)
            PermRow("READ_PHONE_STATE (SIM 1 / SIM 2 Slots)", permissions.readPhoneStateGranted)
            PermRow("RECORD_AUDIO (SIP VoIP Mic + AEC)", permissions.recordAudioGranted)
            PermRow("POST_NOTIFICATIONS (Call Foreground Guard)", permissions.postNotificationsGranted)
            PermRow("READ_CONTACTS (Phonebook Search)", permissions.readContactsGranted)
            PermRow("BLUETOOTH_CONNECT (BT Headset Routing)", permissions.bluetoothConnectGranted)
            PermRow("Battery Optimization Unrestricted", permissions.batteryOptimizationIgnored)

            Spacer(Modifier.height(4.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRequestPermissions,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Request Permissions")
                }
                OutlinedButton(
                    onClick = onOpenBatterySettings,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Battery Settings")
                }
            }
            TextButton(onClick = onOpenDiagnostics, modifier = Modifier.align(Alignment.End)) {
                Text("View Carrier / NAT Troubleshooting Notes", color = telecom.sipAccent)
            }
        }
    }
}

@Composable
private fun PermRow(label: String, granted: Boolean) {
    val telecom = LocalTelecomColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (granted) "Granted" else "Needed",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (granted) telecom.simAccent else telecom.warning
        )
    }
}

@Composable
private fun SipAccountEditorDialog(
    initial: SipAccount?,
    initialPassword: String,
    onDismiss: () -> Unit,
    onSave: (SipAccount, sipPassword: String, turnPassword: String) -> Unit
) {
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var username by remember { mutableStateOf(initial?.username ?: "") }
    var authUsername by remember { mutableStateOf(initial?.authUsername ?: "") }
    var password by remember { mutableStateOf(initialPassword) }
    var passwordVisible by remember { mutableStateOf(false) }
    var domain by remember { mutableStateOf(initial?.domain ?: "") }
    var portText by remember { mutableStateOf((initial?.port ?: 5060).toString()) }
    var outboundProxy by remember { mutableStateOf(initial?.outboundProxy ?: "") }
    var transport by remember { mutableStateOf(initial?.transport ?: SipTransport.UDP) }
    var stunServer by remember { mutableStateOf(initial?.stunServer ?: "stun.l.google.com:19302") }
    var turnServer by remember { mutableStateOf(initial?.turnServer ?: "") }
    var turnUsername by remember { mutableStateOf(initial?.turnUsername ?: "") }
    var turnPassword by remember { mutableStateOf("") }
    var keepAliveText by remember { mutableStateOf((initial?.keepAliveIntervalSec ?: 25).toString()) }
    var expiryText by remember { mutableStateOf((initial?.registerExpirySec ?: 300).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (initial == null) "Add SIP VoIP Account" else "Edit SIP Account")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Account Name (e.g. Office PBX)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("sip_label_input")
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("SIP Username / Extension *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("sip_username_input")
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("SIP Password (Keystore Encrypted)") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = "Toggle password visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("sip_password_input")
                )
                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it },
                    label = { Text("SIP Domain / Registrar Server *") },
                    placeholder = { Text("sip.example.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("sip_domain_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter { c -> c.isDigit() } },
                        label = { Text("Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = keepAliveText,
                        onValueChange = { keepAliveText = it.filter { c -> c.isDigit() } },
                        label = { Text("Keep-Alive (s)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text("Transport Protocol", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SipTransport.entries.forEach { t ->
                        FilterChip(
                            selected = transport == t,
                            onClick = {
                                transport = t
                                if (portText == "5060" || portText == "5061") {
                                    portText = t.defaultPort.toString()
                                }
                            },
                            label = { Text(t.protocolName) }
                        )
                    }
                }

                OutlinedTextField(
                    value = authUsername,
                    onValueChange = { authUsername = it },
                    label = { Text("Auth Username (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = outboundProxy,
                    onValueChange = { outboundProxy = it },
                    label = { Text("Outbound Proxy (optional host:port)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = stunServer,
                    onValueChange = { stunServer = it },
                    label = { Text("STUN Server (NAT Discovery)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = turnServer,
                    onValueChange = { turnServer = it },
                    label = { Text("TURN Server (optional host:port)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (turnServer.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = turnUsername,
                            onValueChange = { turnUsername = it },
                            label = { Text("TURN User") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = turnPassword,
                            onValueChange = { turnPassword = it },
                            label = { Text("TURN Pass") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(
                    value = expiryText,
                    onValueChange = { expiryText = it.filter { c -> c.isDigit() } },
                    label = { Text("Register Expiry (sec)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val acct = SipAccount(
                        id = initial?.id.orEmpty(),
                        label = label.ifBlank { "${username.trim()}@${domain.trim()}" },
                        username = username.trim(),
                        authUsername = authUsername.trim(),
                        domain = domain.trim(),
                        port = portText.toIntOrNull() ?: transport.defaultPort,
                        outboundProxy = outboundProxy.trim(),
                        transport = transport,
                        stunServer = stunServer.trim(),
                        turnServer = turnServer.trim(),
                        turnUsername = turnUsername.trim(),
                        keepAliveIntervalSec = (keepAliveText.toIntOrNull() ?: 25).coerceIn(10, 120),
                        registerExpirySec = (expiryText.toIntOrNull() ?: 300).coerceIn(60, 3600),
                        isActive = true
                    )
                    onSave(acct, password, turnPassword)
                },
                enabled = username.isNotBlank() && domain.isNotBlank(),
                modifier = Modifier.testTag("save_sip_account_button")
            ) {
                Text("Save & Register")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
