package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.NexCallApp
import com.example.model.ActiveCallState
import com.example.model.AudioRoute
import com.example.model.CallDirection
import com.example.model.CallLogDisplayItem
import com.example.model.CallMode
import com.example.model.CallStatus
import com.example.model.ContactItem
import com.example.model.SimSlotInfo
import com.example.model.SipAccount
import com.example.model.SipRegistrationState
import com.example.model.StunTestResult
import com.example.service.NetworkSnapshot
import com.example.service.SipCallService
import com.example.sip.StunClient
import com.example.telecom.SimCallResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PermissionStatusSnapshot(
    val callPhoneGranted: Boolean = false,
    val readPhoneStateGranted: Boolean = false,
    val recordAudioGranted: Boolean = false,
    val postNotificationsGranted: Boolean = true,
    val readContactsGranted: Boolean = false,
    val bluetoothConnectGranted: Boolean = true,
    val batteryOptimizationIgnored: Boolean = false
) {
    val missingCriticalForSim: Boolean get() = !callPhoneGranted || !readPhoneStateGranted
    val missingCriticalForSip: Boolean get() = !recordAudioGranted || !postNotificationsGranted
}

enum class CallLogFilter(val label: String) {
    ALL("All"),
    SIM("SIM"),
    SIP("SIP VoIP"),
    MISSED("Missed")
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as NexCallApp
    private val repository = app.repository
    private val simCallManager = app.simCallManager
    private val sipEngine = app.sipEngine

    val sipAccounts: StateFlow<List<SipAccount>> = repository.sipAccounts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val callLogs: StateFlow<List<CallLogDisplayItem>> = repository.callLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sipRegistrationState: StateFlow<SipRegistrationState> = sipEngine.registrationState
    val activeCallState: StateFlow<ActiveCallState> = sipEngine.callState
    val networkSnapshot: StateFlow<NetworkSnapshot> = app.networkMonitor.snapshot

    private val _callMode = MutableStateFlow(CallMode.SIM)
    val callMode: StateFlow<CallMode> = _callMode.asStateFlow()

    private val _dialInput = MutableStateFlow("")
    val dialInput: StateFlow<String> = _dialInput.asStateFlow()

    private val _simSlots = MutableStateFlow<List<SimSlotInfo>>(emptyList())
    val simSlots: StateFlow<List<SimSlotInfo>> = _simSlots.asStateFlow()

    private val _selectedSimSlot = MutableStateFlow<SimSlotInfo?>(null)
    val selectedSimSlot: StateFlow<SimSlotInfo?> = _selectedSimSlot.asStateFlow()

    private val _deviceContacts = MutableStateFlow<List<ContactItem>>(emptyList())
    private val _contactSearchQuery = MutableStateFlow("")
    val contactSearchQuery: StateFlow<String> = _contactSearchQuery.asStateFlow()

    val contacts: StateFlow<List<ContactItem>> = combine(
        repository.quickContacts,
        _deviceContacts,
        _contactSearchQuery
    ) { quick, device, query ->
        val merged = quick + device
        val q = query.trim().lowercase()
        if (q.isEmpty()) merged
        else merged.filter {
            it.name.lowercase().contains(q) ||
                it.phoneNumber.lowercase().contains(q) ||
                (it.sipUri?.lowercase()?.contains(q) == true)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _logFilter = MutableStateFlow(CallLogFilter.ALL)
    val logFilter: StateFlow<CallLogFilter> = _logFilter.asStateFlow()

    val filteredCallLogs: StateFlow<List<CallLogDisplayItem>> = combine(
        callLogs,
        _logFilter
    ) { logs, filter ->
        when (filter) {
            CallLogFilter.ALL -> logs
            CallLogFilter.SIM -> logs.filter { it.mode == CallMode.SIM }
            CallLogFilter.SIP -> logs.filter { it.mode == CallMode.SIP }
            CallLogFilter.MISSED -> logs.filter { it.direction == CallDirection.MISSED }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _permissions = MutableStateFlow(PermissionStatusSnapshot())
    val permissions: StateFlow<PermissionStatusSnapshot> = _permissions.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    private val _stunTestResult = MutableStateFlow<StunTestResult?>(null)
    val stunTestResult: StateFlow<StunTestResult?> = _stunTestResult.asStateFlow()

    private val _isRunningStunTest = MutableStateFlow(false)
    val isRunningStunTest: StateFlow<Boolean> = _isRunningStunTest.asStateFlow()

    private var toneGenerator: ToneGenerator? = null

    init {
        refreshSystemState()
        autoRegisterSavedAccount()
    }

    fun refreshSystemState() {
        val ctx = getApplication<Application>()
        val callGranted = hasPerm(ctx, Manifest.permission.CALL_PHONE)
        val phoneStateGranted = hasPerm(ctx, Manifest.permission.READ_PHONE_STATE)
        val audioGranted = hasPerm(ctx, Manifest.permission.RECORD_AUDIO)
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPerm(ctx, Manifest.permission.POST_NOTIFICATIONS)
        } else true
        val contactsGranted = hasPerm(ctx, Manifest.permission.READ_CONTACTS)
        val btGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPerm(ctx, Manifest.permission.BLUETOOTH_CONNECT)
        } else true

        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryIgnored = pm.isIgnoringBatteryOptimizations(ctx.packageName)

        _permissions.value = PermissionStatusSnapshot(
            callPhoneGranted = callGranted,
            readPhoneStateGranted = phoneStateGranted,
            recordAudioGranted = audioGranted,
            postNotificationsGranted = notifGranted,
            readContactsGranted = contactsGranted,
            bluetoothConnectGranted = btGranted,
            batteryOptimizationIgnored = batteryIgnored
        )

        val loadedSlots = simCallManager.loadAvailableSimSlots()
        _simSlots.value = loadedSlots
        if (_selectedSimSlot.value == null || loadedSlots.none { it.subscriptionId == _selectedSimSlot.value?.subscriptionId }) {
            _selectedSimSlot.value = loadedSlots.firstOrNull()
        }

        if (contactsGranted) {
            viewModelScope.launch {
                _deviceContacts.value = repository.loadDeviceContacts()
            }
        }
    }

    private fun autoRegisterSavedAccount() {
        viewModelScope.launch {
            val active = repository.getActiveSipAccountOnce() ?: return@launch
            val pwd = repository.getSipPassword(active.id)
            if (pwd.isNotEmpty() || active.username.isNotBlank()) {
                sipEngine.register(active, pwd, networkSnapshot.value.transportLabel)
            }
        }
    }

    fun setCallMode(mode: CallMode) {
        _callMode.value = mode
    }

    fun selectSimSlot(slot: SimSlotInfo) {
        _selectedSimSlot.value = slot
        _callMode.value = CallMode.SIM
    }

    fun setDialInput(value: String) {
        _dialInput.value = value
    }

    fun appendDialChar(ch: String) {
        _dialInput.value += ch
        playKeypadTone(ch.firstOrNull())
    }

    fun backspaceDialInput() {
        val current = _dialInput.value
        if (current.isNotEmpty()) {
            _dialInput.value = current.dropLast(1)
        }
    }

    fun clearDialInput() {
        _dialInput.value = ""
    }

    fun setContactSearchQuery(q: String) {
        _contactSearchQuery.value = q
    }

    fun setLogFilter(filter: CallLogFilter) {
        _logFilter.value = filter
    }

    fun clearStatusBanner() {
        _statusBannerMessage.value = null
    }

    fun placeCall(
        targetOverride: String? = null,
        modeOverride: CallMode? = null,
        displayName: String? = null
    ) {
        val target = (targetOverride ?: _dialInput.value).trim()
        if (target.isEmpty()) {
            _statusBannerMessage.value = "Enter a phone number or SIP URI first."
            return
        }

        val mode = modeOverride ?: _callMode.value
        if (mode == CallMode.SIM) {
            placeSimCallInternal(target, displayName)
        } else {
            placeSipCallInternal(target, displayName)
        }
    }

    private fun placeSimCallInternal(number: String, displayName: String?) {
        val slot = _selectedSimSlot.value
        val result = simCallManager.placeSimCall(number, slot)
        when (result) {
            is SimCallResult.Placed -> {
                val detail = if (result.usedActionDialFallback) {
                    "Opened System Dialer (grant CALL_PHONE for direct dial)"
                } else {
                    "Placed via ${result.usedSlotLabel}"
                }
                viewModelScope.launch {
                    repository.recordCallLog(
                        remoteAddress = number,
                        remoteName = displayName,
                        mode = CallMode.SIM,
                        direction = CallDirection.OUTGOING,
                        status = CallStatus.PLACED_SIM,
                        statusDetail = detail,
                        simSlotLabel = result.usedSlotLabel,
                        durationSeconds = 0L
                    )
                }
            }
            is SimCallResult.Error -> {
                _statusBannerMessage.value = result.message
            }
        }
    }

    private fun placeSipCallInternal(target: String, displayName: String?) {
        if (!_permissions.value.recordAudioGranted) {
            _statusBannerMessage.value = "Microphone permission (RECORD_AUDIO) is required for SIP VoIP calls."
            return
        }
        val activeAcct = sipAccounts.value.firstOrNull { it.isActive }
        if (activeAcct == null) {
            _statusBannerMessage.value = "Add and register a SIP account in Accounts first."
            return
        }
        SipCallService.startCallGuard(getApplication())
        sipEngine.startOutgoingCall(target, displayName)
    }

    fun answerIncomingSipCall() {
        SipCallService.startCallGuard(getApplication())
        sipEngine.answerIncomingCall()
    }

    fun declineIncomingSipCall() = sipEngine.declineIncomingCall()
    fun hangUpSipCall() = sipEngine.hangUpCall()
    fun toggleMute() = sipEngine.toggleMute()
    fun toggleHold() = sipEngine.toggleHold()
    fun setAudioRoute(route: AudioRoute) = sipEngine.setAudioRoute(route)
    fun sendInCallDtmf(digit: Char) {
        playKeypadTone(digit)
        sipEngine.sendDtmf(digit)
    }
    fun dismissEndedCall() = sipEngine.dismissEndedCall()

    fun redialEndedViaSim(remoteUri: String, displayName: String?) {
        val extracted = remoteUri
            .removePrefix("sip:")
            .removePrefix("sips:")
            .substringBefore("@")
            .substringBefore(";")
        sipEngine.dismissEndedCall()
        _callMode.value = CallMode.SIM
        _dialInput.value = extracted
        placeSimCallInternal(extracted, displayName)
    }

    fun saveAndRegisterSipAccount(
        account: SipAccount,
        sipPassword: String,
        turnPassword: String
    ) {
        viewModelScope.launch {
            val existingPwd = if (sipPassword.isBlank() && account.id.isNotBlank()) {
                repository.getSipPassword(account.id)
            } else {
                sipPassword
            }
            repository.saveSipAccount(account.copy(isActive = true), existingPwd, turnPassword)
            val updated = repository.getActiveSipAccountOnce() ?: account
            sipEngine.register(updated, existingPwd, networkSnapshot.value.transportLabel)
            _statusBannerMessage.value = "Saving to Android Keystore & registering ${updated.sipUri}..."
        }
    }

    fun switchAndRegisterAccount(account: SipAccount) {
        viewModelScope.launch {
            repository.setActiveSipAccount(account.id)
            val pwd = repository.getSipPassword(account.id)
            sipEngine.register(account, pwd, networkSnapshot.value.transportLabel)
        }
    }

    fun registerActiveAccount() {
        viewModelScope.launch {
            val active = repository.getActiveSipAccountOnce()
            if (active == null) {
                _statusBannerMessage.value = "No SIP account configured."
                return@launch
            }
            val pwd = repository.getSipPassword(active.id)
            sipEngine.register(active, pwd, networkSnapshot.value.transportLabel)
        }
    }

    fun unregisterActiveAccount() {
        sipEngine.unregister()
    }

    fun deleteSipAccount(accountId: String) {
        viewModelScope.launch {
            val wasActive = sipAccounts.value.firstOrNull { it.id == accountId }?.isActive == true
            repository.deleteSipAccount(accountId)
            if (wasActive) {
                sipEngine.unregister()
            }
        }
    }

    fun getStoredPasswordForEdit(accountId: String): String =
        repository.getSipPassword(accountId)

    fun saveQuickContact(
        id: String?,
        name: String,
        phoneNumber: String,
        sipUri: String?,
        isFavorite: Boolean
    ) {
        viewModelScope.launch {
            repository.saveQuickContact(id, name, phoneNumber, sipUri, isFavorite)
        }
    }

    fun deleteQuickContact(id: String) {
        viewModelScope.launch {
            repository.deleteQuickContact(id)
        }
    }

    fun deleteCallLog(id: Long) {
        viewModelScope.launch { repository.deleteCallLog(id) }
    }

    fun clearCallLogs() {
        viewModelScope.launch { repository.clearCallLogs() }
    }

    fun runStunDiagnostic(stunServer: String) {
        if (_isRunningStunTest.value) return
        _isRunningStunTest.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val res = StunClient.discoverPublicAddress(stunServerSpec = stunServer)
            _stunTestResult.value = res
            _isRunningStunTest.value = false
        }
    }

    private fun playKeypadTone(ch: Char?) {
        val toneType = when (ch) {
            '0' -> ToneGenerator.TONE_DTMF_0
            '1' -> ToneGenerator.TONE_DTMF_1
            '2' -> ToneGenerator.TONE_DTMF_2
            '3' -> ToneGenerator.TONE_DTMF_3
            '4' -> ToneGenerator.TONE_DTMF_4
            '5' -> ToneGenerator.TONE_DTMF_5
            '6' -> ToneGenerator.TONE_DTMF_6
            '7' -> ToneGenerator.TONE_DTMF_7
            '8' -> ToneGenerator.TONE_DTMF_8
            '9' -> ToneGenerator.TONE_DTMF_9
            '*' -> ToneGenerator.TONE_DTMF_S
            '#' -> ToneGenerator.TONE_DTMF_P
            else -> return
        }
        runCatching {
            if (toneGenerator == null) {
                toneGenerator = ToneGenerator(AudioManager.STREAM_DTMF, 65)
            }
            toneGenerator?.startTone(toneType, 90)
        }
    }

    private fun hasPerm(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override fun onCleared() {
        runCatching { toneGenerator?.release() }
        toneGenerator = null
        super.onCleared()
    }
}
