package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.model.ActiveCallState
import com.example.model.CallMode
import com.example.ui.MainViewModel
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.ActiveCallScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.DialerScreen
import com.example.ui.screens.RecentsScreen
import com.example.ui.theme.HACallingTheme

object AppRoutes {
    const val DIALER = "dialer"
    const val RECENTS = "recents"
    const val CONTACTS = "contacts"
    const val ACCOUNTS = "accounts"
    const val DIAGNOSTICS = "diagnostics"
}

private data class NavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val MAIN_TABS = listOf(
    NavTab(AppRoutes.DIALER, "Dialer", Icons.Filled.Dialpad, Icons.Outlined.Dialpad),
    NavTab(AppRoutes.RECENTS, "Recents", Icons.Filled.History, Icons.Outlined.History),
    NavTab(AppRoutes.CONTACTS, "Contacts", Icons.Filled.Contacts, Icons.Outlined.Contacts),
    NavTab(AppRoutes.ACCOUNTS, "SIP", Icons.Filled.SettingsEthernet, Icons.Outlined.SettingsEthernet)
)

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDialIntent(intent)

        setContent {
            HACallingTheme {
                HACallingRoot(
                    viewModel = viewModel,
                    onOpenBatterySettings = { openBatteryOptimizationSettings() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDialIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemState()
    }

    private fun handleDialIntent(intent: Intent?) {
        val data = intent?.data ?: return
        when (data.scheme?.lowercase()) {
            "tel" -> {
                viewModel.setCallMode(CallMode.SIM)
                viewModel.setDialInput(data.schemeSpecificPart.orEmpty())
            }
            "sip", "sips" -> {
                viewModel.setCallMode(CallMode.SIP)
                viewModel.setDialInput(data.toString())
            }
        }
    }

    private fun openBatteryOptimizationSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}

@Composable
private fun HACallingRoot(
    viewModel: MainViewModel,
    onOpenBatterySettings: () -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val dialInput by viewModel.dialInput.collectAsStateWithLifecycle()
    val callMode by viewModel.callMode.collectAsStateWithLifecycle()
    val simSlots by viewModel.simSlots.collectAsStateWithLifecycle()
    val selectedSimSlot by viewModel.selectedSimSlot.collectAsStateWithLifecycle()
    val sipAccounts by viewModel.sipAccounts.collectAsStateWithLifecycle()
    val sipRegState by viewModel.sipRegistrationState.collectAsStateWithLifecycle()
    val activeCallState by viewModel.activeCallState.collectAsStateWithLifecycle()
    val networkSnapshot by viewModel.networkSnapshot.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val filteredLogs by viewModel.filteredCallLogs.collectAsStateWithLifecycle()
    val logFilter by viewModel.logFilter.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val contactSearch by viewModel.contactSearchQuery.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.statusBannerMessage.collectAsStateWithLifecycle()
    val stunResult by viewModel.stunTestResult.collectAsStateWithLifecycle()
    val isTestingStun by viewModel.isRunningStunTest.collectAsStateWithLifecycle()

    val activeSipAccount = sipAccounts.firstOrNull { it.isActive }

    val permissionList = remember {
        buildList {
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_CONTACTS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }.toTypedArray()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshSystemState()
    }

    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    // Active / Incoming / Ended SIP Call Full-Screen Overlay
    if (activeCallState !is ActiveCallState.Idle) {
        ActiveCallScreen(
            callState = activeCallState,
            onAnswer = { viewModel.answerIncomingSipCall() },
            onDecline = { viewModel.declineIncomingSipCall() },
            onHangUp = { viewModel.hangUpSipCall() },
            onToggleMute = { viewModel.toggleMute() },
            onToggleHold = { viewModel.toggleHold() },
            onSelectAudioRoute = { viewModel.setAudioRoute(it) },
            onSendDtmf = { viewModel.sendInCallDtmf(it) },
            onDismissEnded = { viewModel.dismissEndedCall() },
            onRedialViaSim = { uri, name -> viewModel.redialEndedViaSim(uri, name) }
        )
        return
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val showChrome = currentDestination?.route != AppRoutes.DIAGNOSTICS

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (showChrome && !useRail) {
                    NavigationBar {
                        MAIN_TABS.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_tab_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showChrome && useRail) {
                    NavigationRail {
                        MAIN_TABS.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_tab_${tab.route}")
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = AppRoutes.DIALER,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(AppRoutes.DIALER) {
                        DialerScreen(
                            dialInput = dialInput,
                            callMode = callMode,
                            simSlots = simSlots,
                            selectedSimSlot = selectedSimSlot,
                            activeSipAccount = activeSipAccount,
                            sipRegistrationState = sipRegState,
                            networkSnapshot = networkSnapshot,
                            permissions = permissions,
                            onDialInputChange = viewModel::setDialInput,
                            onAppendDigit = viewModel::appendDialChar,
                            onBackspace = viewModel::backspaceDialInput,
                            onClearInput = viewModel::clearDialInput,
                            onCallModeChange = viewModel::setCallMode,
                            onSelectSimSlot = viewModel::selectSimSlot,
                            onPlaceCall = { viewModel.placeCall() },
                            onOpenAccounts = { navController.navigate(AppRoutes.ACCOUNTS) },
                            onRequestPermissions = { permissionLauncher.launch(permissionList) }
                        )
                    }
                    composable(AppRoutes.RECENTS) {
                        RecentsScreen(
                            logs = filteredLogs,
                            selectedFilter = logFilter,
                            onFilterChange = viewModel::setLogFilter,
                            onCallTarget = { addr, mode, name ->
                                viewModel.placeCall(targetOverride = addr, modeOverride = mode, displayName = name)
                            },
                            onClearLogs = viewModel::clearCallLogs
                        )
                    }
                    composable(AppRoutes.CONTACTS) {
                        ContactsScreen(
                            contacts = contacts,
                            searchQuery = contactSearch,
                            hasContactsPermission = permissions.readContactsGranted,
                            onSearchQueryChange = viewModel::setContactSearchQuery,
                            onRequestContactsPermission = {
                                permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS))
                            },
                            onCallContact = { target, mode, name ->
                                viewModel.placeCall(targetOverride = target, modeOverride = mode, displayName = name)
                            },
                            onSaveQuickContact = viewModel::saveQuickContact,
                            onDeleteQuickContact = viewModel::deleteQuickContact
                        )
                    }
                    composable(AppRoutes.ACCOUNTS) {
                        AccountsScreen(
                            accounts = sipAccounts,
                            registrationState = sipRegState,
                            networkSnapshot = networkSnapshot,
                            permissions = permissions,
                            getStoredPassword = viewModel::getStoredPasswordForEdit,
                            onSaveAccount = viewModel::saveAndRegisterSipAccount,
                            onSwitchAccount = viewModel::switchAndRegisterAccount,
                            onRegisterActive = viewModel::registerActiveAccount,
                            onUnregisterActive = viewModel::unregisterActiveAccount,
                            onDeleteAccount = viewModel::deleteSipAccount,
                            onRequestPermissions = { permissionLauncher.launch(permissionList) },
                            onOpenBatterySettings = onOpenBatterySettings,
                            onOpenDiagnostics = { navController.navigate(AppRoutes.DIAGNOSTICS) }
                        )
                    }
                    composable(AppRoutes.DIAGNOSTICS) {
                        DiagnosticsScreen(
                            defaultStunServer = activeSipAccount?.stunServer ?: "stun.l.google.com:19302",
                            stunResult = stunResult,
                            isTestingStun = isTestingStun,
                            onRunStunTest = viewModel::runStunDiagnostic,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
