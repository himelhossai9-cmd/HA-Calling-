package com.example

import android.app.Application
import com.example.data.CallRepository
import com.example.data.HACallingDatabase
import com.example.data.SecureCredentialVault
import com.example.model.CallDirection
import com.example.model.CallMode
import com.example.model.CallStatus
import com.example.service.AudioRoutingManager
import com.example.service.NetworkMonitor
import com.example.sip.SipClientEngine
import com.example.telecom.SimCallManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NexCallApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: HACallingDatabase
        private set

    lateinit var credentialVault: SecureCredentialVault
        private set

    lateinit var repository: CallRepository
        private set

    lateinit var simCallManager: SimCallManager
        private set

    lateinit var audioRoutingManager: AudioRoutingManager
        private set

    lateinit var networkMonitor: NetworkMonitor
        private set

    lateinit var sipEngine: SipClientEngine
        private set

    override fun onCreate() {
        super.onCreate()
        database = HACallingDatabase.getInstance(this)
        credentialVault = SecureCredentialVault(this)
        repository = CallRepository(this, database, credentialVault)
        simCallManager = SimCallManager(this)
        audioRoutingManager = AudioRoutingManager(this)
        networkMonitor = NetworkMonitor(this)

        sipEngine = SipClientEngine(
            audioRoutingManager = audioRoutingManager,
            onCallCompleted = { summary ->
                appScope.launch {
                    val direction = when {
                        summary.isIncoming && summary.durationSec == 0L && summary.sipCode >= 400 ->
                            CallDirection.MISSED
                        summary.isIncoming -> CallDirection.INCOMING
                        else -> CallDirection.OUTGOING
                    }
                    val status = when {
                        summary.durationSec > 0L || summary.sipCode == 200 -> CallStatus.COMPLETED
                        summary.sipCode == 486 -> CallStatus.BUSY
                        summary.sipCode == 487 -> CallStatus.CANCELLED
                        summary.sipCode == 408 || summary.sipCode == 480 -> CallStatus.NO_ANSWER
                        else -> CallStatus.FAILED
                    }
                    repository.recordCallLog(
                        remoteAddress = summary.remoteUri,
                        remoteName = summary.remoteDisplayName,
                        mode = CallMode.SIP,
                        direction = direction,
                        status = status,
                        statusDetail = summary.reason,
                        sipAccountLabel = summary.accountLabel,
                        durationSeconds = summary.durationSec
                    )
                }
            }
        )

        networkMonitor.start()
        appScope.launch {
            networkMonitor.networkChangedEvents.collect { snap ->
                sipEngine.onNetworkChanged(snap.transportLabel, snap.isConnected)
            }
        }
    }
}
