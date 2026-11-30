package com.example.sip

import com.example.model.ActiveCallInfo
import com.example.model.ActiveCallState
import com.example.model.AudioRoute
import com.example.model.NetworkQuality
import com.example.model.SipAccount
import com.example.model.SipRegistrationState
import com.example.model.SipTransport
import com.example.service.AudioRoutingManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLSocketFactory

data class CompletedCallSummary(
    val remoteUri: String,
    val remoteDisplayName: String?,
    val isIncoming: Boolean,
    val accountLabel: String,
    val sipCode: Int,
    val reason: String,
    val durationSec: Long
)

/**
 * Production RFC 3261 SIP User Agent Engine supporting:
 * - UDP, TCP, and TLS transports
 * - 401/407 Digest Authentication
 * - STUN NAT traversal + rport symmetric NAT detection
 * - Periodic registration refresh + NAT keep-alive packets
 * - Network-switch auto-recovery (re-REGISTER + re-INVITE)
 * - Outgoing/Incoming calls, Hold/Unhold, RFC 4733 + SIP INFO DTMF
 */
class SipClientEngine(
    private val audioRoutingManager: AudioRoutingManager,
    private val onCallCompleted: (CompletedCallSummary) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _registrationState = MutableStateFlow<SipRegistrationState>(SipRegistrationState.Unregistered)
    val registrationState: StateFlow<SipRegistrationState> = _registrationState.asStateFlow()

    private val _callState = MutableStateFlow<ActiveCallState>(ActiveCallState.Idle)
    val callState: StateFlow<ActiveCallState> = _callState.asStateFlow()

    val rtpEngine = RtpAudioEngine()

    private var currentAccount: SipAccount? = null
    private var currentPassword: String = ""
    private var currentNetworkLabel: String = "Wi-Fi"

    private var udpSocket: DatagramSocket? = null
    private var streamSocket: Socket? = null
    private var streamOut: OutputStream? = null

    private var readerJob: Job? = null
    private var keepAliveJob: Job? = null
    private var registerRefreshJob: Job? = null
    private var callTimerJob: Job? = null
    private var qualityBridgeJob: Job? = null

    private var advertisedIp: String = "127.0.0.1"
    private var advertisedSipPort: Int = 5060
    private var lastRttMs: Int = 25

    private val cseqCounter = AtomicInteger(100)
    private var regCallId: String = UUID.randomUUID().toString()
    private var regFromTag: String = randomTag()

    private val pendingResponses = ConcurrentHashMap<String, CompletableDeferred<SipMessage>>()

    // Active dialog state
    private var activeDialog: SipDialog? = null
    private var pendingIncomingInvite: IncomingInviteContext? = null

    private data class SipDialog(
        val callId: String,
        val remoteUri: String,
        val remoteDisplayName: String?,
        var remoteTargetUri: String,
        val fromHeader: String,
        var toHeader: String,
        var localTag: String,
        var remoteTag: String,
        var lastInviteCSeq: Int,
        val isIncoming: Boolean,
        val account: SipAccount,
        var connectedAtMs: Long = 0L,
        var isMuted: Boolean = false,
        var isOnHold: Boolean = false,
        var dtmfHistory: String = "",
        var localRtpPort: Int = 0,
        var remoteMediaIp: String = "",
        var remoteMediaPort: Int = 0,
        var negotiatedPayloadType: Int = 0,
        var sdpVersion: Long = 1L
    )

    private data class IncomingInviteContext(
        val invite: SipMessage,
        val info: ActiveCallInfo,
        val localTag: String,
        val toHeaderWithTag: String
    )

    fun register(account: SipAccount, password: String, networkLabel: String = currentNetworkLabel) {
        currentNetworkLabel = networkLabel
        currentAccount = account
        currentPassword = password
        regCallId = UUID.randomUUID().toString()
        regFromTag = randomTag()

        scope.launch {
            performConnectAndRegister(account, password, isRecovery = false)
        }
    }

    fun unregister() {
        val account = currentAccount
        val pwd = currentPassword
        scope.launch {
            if (account != null && _registrationState.value is SipRegistrationState.Registered) {
                runCatching { sendRegisterRequest(account, pwd, expiresOverride = 0) }
            }
            teardownTransport()
            currentAccount = null
            currentPassword = ""
            _registrationState.value = SipRegistrationState.Unregistered
        }
    }

    fun onNetworkChanged(networkLabel: String, isConnected: Boolean) {
        currentNetworkLabel = networkLabel
        rtpEngine.updateNetworkLabel(networkLabel)

        val account = currentAccount ?: return
        if (!isConnected) {
            _registrationState.value = SipRegistrationState.Reconnecting("Waiting for network ($networkLabel)...")
            val currentCall = _callState.value
            if (currentCall is ActiveCallState.Connected) {
                _callState.value = ActiveCallState.Reconnecting(
                    info = currentCall.info,
                    reason = "Network offline — holding session for recovery..."
                )
            }
            return
        }

        // Network transitioned (e.g. Wi-Fi <-> Teletalk Mobile Data)
        _registrationState.value = SipRegistrationState.Reconnecting("Network switched to $networkLabel — re-registering...")
        scope.launch {
            val activeCall = activeDialog
            val wasConnected = _callState.value is ActiveCallState.Connected || _callState.value is ActiveCallState.Reconnecting
            if (wasConnected && activeCall != null) {
                _callState.value = ActiveCallState.Reconnecting(
                    info = buildCallInfo(activeCall),
                    reason = "Network switched to $networkLabel — recovering media..."
                )
            }
            performConnectAndRegister(account, currentPassword, isRecovery = true)

            // If a SIP call was active, send a re-INVITE with new STUN/local SDP address
            if (wasConnected && activeCall != null) {
                recoverActiveCallMedia(activeCall)
            }
        }
    }

    private suspend fun performConnectAndRegister(
        account: SipAccount,
        password: String,
        isRecovery: Boolean
    ) {
        _registrationState.value = if (isRecovery) {
            SipRegistrationState.Reconnecting("Re-establishing ${account.transport.protocolName} socket...")
        } else {
            SipRegistrationState.Registering(account.label)
        }

        try {
            teardownTransport()
            openTransport(account)

            // Run STUN discovery for NAT public IP/port mapping
            val stunResult = StunClient.discoverPublicAddress(
                stunServerSpec = account.stunServer,
                existingSocket = if (account.transport == SipTransport.UDP) udpSocket else null,
                timeoutMs = 1800
            )
            advertisedIp = stunResult.mappedPublicIp ?: StunClient.getBestLocalIpv4Address()
            advertisedSipPort = stunResult.mappedPublicPort ?: localSipPort()
            lastRttMs = stunResult.latencyMs.toInt()

            val result = sendRegisterRequest(account, password, expiresOverride = null)
            if (result.statusCode in 200..299) {
                val expiresSec = result.extractContactExpires() ?: account.registerExpirySec
                val now = System.currentTimeMillis()
                _registrationState.value = SipRegistrationState.Registered(
                    accountId = account.id,
                    accountUri = account.sipUri,
                    transport = account.transport,
                    publicIp = advertisedIp,
                    publicPort = advertisedSipPort,
                    rttMs = lastRttMs,
                    expiresAtMs = now + expiresSec * 1000L,
                    lastKeepAliveMs = now
                )
                startKeepAliveLoop(account)
                startRegistrationRefreshLoop(account, password, expiresSec)
            } else {
                _registrationState.value = SipRegistrationState.Error(
                    sipCode = result.statusCode,
                    message = describeSipStatus(result.statusCode, result.reasonPhrase)
                )
            }
        } catch (t: Throwable) {
            _registrationState.value = SipRegistrationState.Error(
                sipCode = 0,
                message = "Connection failed (${account.targetHost}:${account.targetPort}): ${t.localizedMessage ?: t.javaClass.simpleName}"
            )
        }
    }

    private fun openTransport(account: SipAccount) {
        when (account.transport) {
            SipTransport.UDP -> {
                val sock = DatagramSocket(0)
                sock.reuseAddress = true
                udpSocket = sock
                advertisedSipPort = sock.localPort
                readerJob = scope.launch { runUdpReader(sock) }
            }
            SipTransport.TCP -> {
                val sock = Socket()
                sock.connect(InetSocketAddress(account.targetHost, account.targetPort), 6000)
                sock.keepAlive = true
                streamSocket = sock
                streamOut = sock.getOutputStream()
                advertisedSipPort = sock.localPort
                readerJob = scope.launch { runStreamReader(sock.getInputStream()) }
            }
            SipTransport.TLS -> {
                val factory = SSLSocketFactory.getDefault()
                val sock = factory.createSocket()
                sock.connect(InetSocketAddress(account.targetHost, account.targetPort), 7000)
                sock.keepAlive = true
                streamSocket = sock
                streamOut = sock.getOutputStream()
                advertisedSipPort = sock.localPort
                readerJob = scope.launch { runStreamReader(sock.getInputStream()) }
            }
        }
    }

    private fun teardownTransport() {
        keepAliveJob?.cancel()
        keepAliveJob = null
        registerRefreshJob?.cancel()
        registerRefreshJob = null
        readerJob?.cancel()
        readerJob = null
        pendingResponses.values.forEach { it.cancel() }
        pendingResponses.clear()
        runCatching { udpSocket?.close() }
        udpSocket = null
        runCatching { streamOut?.close() }
        streamOut = null
        runCatching { streamSocket?.close() }
        streamSocket = null
    }

    private fun localSipPort(): Int {
        return udpSocket?.localPort ?: streamSocket?.localPort ?: 5060
    }

    private suspend fun sendRegisterRequest(
        account: SipAccount,
        password: String,
        expiresOverride: Int?
    ): SipMessage {
        val expires = expiresOverride ?: account.registerExpirySec
        val requestUri = "sip:${account.domain}"
        val aor = "<${account.sipUri}>"
        val branch = randomBranch()
        val cseq = cseqCounter.incrementAndGet()
        val transportName = account.transport.protocolName

        val msg = SipMessage(
            isRequest = true,
            method = "REGISTER",
            requestUri = requestUri
        )
            .addHeader("Via", "SIP/2.0/$transportName $advertisedIp:$advertisedSipPort;rport;branch=$branch")
            .addHeader("Max-Forwards", "70")
            .addHeader("From", "$aor;tag=$regFromTag")
            .addHeader("To", aor)
            .addHeader("Call-ID", regCallId)
            .addHeader("CSeq", "$cseq REGISTER")
            .addHeader(
                "Contact",
                "<sip:${account.username}@$advertisedIp:$advertisedSipPort;transport=${transportName.lowercase()}>;expires=$expires"
            )
            .addHeader("Expires", expires.toString())
            .addHeader("Allow", "INVITE, ACK, CANCEL, BYE, OPTIONS, INFO")
            .addHeader("User-Agent", "HACalling/1.0 Android")

        val sendTs = System.currentTimeMillis()
        val firstResp = sendAndWaitFinalResponse(account, msg, "$cseq:REGISTER")
            ?: return SipMessage(false, statusCode = 408, reasonPhrase = "Request Timeout (No SIP response)")

        lastRttMs = (System.currentTimeMillis() - sendTs).toInt().coerceAtLeast(1)

        // Update symmetric NAT rport/received if server reported a different IP:port
        firstResp.extractViaReceived()?.let { if (it.isNotBlank()) advertisedIp = it }
        firstResp.extractViaRport()?.let { if (it > 0) advertisedSipPort = it }

        if (firstResp.statusCode == 401 || firstResp.statusCode == 407) {
            val isProxy = firstResp.statusCode == 407
            val challengeHeader = firstResp.getHeader(if (isProxy) "Proxy-Authenticate" else "WWW-Authenticate")
                ?: return firstResp
            val challenge = DigestAuth.parseChallenge(challengeHeader, isProxy) ?: return firstResp

            val authHeaderValue = DigestAuth.buildAuthorizationHeader(
                challenge = challenge,
                username = account.effectiveAuthUser,
                password = password,
                method = "REGISTER",
                digestUri = requestUri
            )

            val cseq2 = cseqCounter.incrementAndGet()
            val authMsg = msg.copy(
                headers = msg.headers.toMutableList()
            )
                .setHeader("Via", "SIP/2.0/$transportName $advertisedIp:$advertisedSipPort;rport;branch=${randomBranch()}")
                .setHeader("CSeq", "$cseq2 REGISTER")
                .setHeader(
                    "Contact",
                    "<sip:${account.username}@$advertisedIp:$advertisedSipPort;transport=${transportName.lowercase()}>;expires=$expires"
                )
                .setHeader(if (isProxy) "Proxy-Authorization" else "Authorization", authHeaderValue)

            val sendTs2 = System.currentTimeMillis()
            val secondResp = sendAndWaitFinalResponse(account, authMsg, "$cseq2:REGISTER")
                ?: return SipMessage(false, statusCode = 408, reasonPhrase = "Auth Request Timeout")
            lastRttMs = (System.currentTimeMillis() - sendTs2).toInt().coerceAtLeast(1)
            return secondResp
        }

        return firstResp
    }

    fun startOutgoingCall(targetInput: String, displayName: String? = null) {
        val account = currentAccount
        if (account == null) {
            val info = ActiveCallInfo(
                callId = UUID.randomUUID().toString(),
                remoteUri = targetInput,
                remoteDisplayName = displayName,
                accountLabel = "No SIP Account",
                transport = SipTransport.UDP,
                isIncoming = false,
                startedAtMs = System.currentTimeMillis()
            )
            _callState.value = ActiveCallState.Ended(
                info = info,
                sipCode = 0,
                reason = "No active SIP account. Add and register a SIP account first.",
                durationSec = 0L
            )
            return
        }

        val normalizedUri = normalizeTargetSipUri(targetInput, account.domain)
        val callId = UUID.randomUUID().toString()
        val localTag = randomTag()
        val info = ActiveCallInfo(
            callId = callId,
            remoteUri = normalizedUri,
            remoteDisplayName = displayName?.takeIf { it.isNotBlank() },
            accountLabel = account.label,
            transport = account.transport,
            isIncoming = false,
            startedAtMs = System.currentTimeMillis()
        )
        _callState.value = ActiveCallState.Connecting(info)

        scope.launch {
            try {
                if (udpSocket == null && streamSocket == null) {
                    openTransport(account)
                }

                val localRtpPort = rtpEngine.prepareSocket()
                val rtpStun = StunClient.discoverPublicAddress(
                    stunServerSpec = account.stunServer,
                    existingSocket = rtpEngine.getSocket(),
                    timeoutMs = 1500
                )
                val mediaIp = rtpStun.mappedPublicIp ?: advertisedIp.ifBlank { StunClient.getBestLocalIpv4Address() }
                val mediaPort = rtpStun.mappedPublicPort ?: localRtpPort

                val sdpOffer = SdpCodec.buildAudioSdp(
                    localOrPublicIp = mediaIp,
                    rtpPort = mediaPort,
                    preferredPayloads = listOf(0, 8),
                    direction = MediaDirection.SENDRECV
                )

                val cseq = cseqCounter.incrementAndGet()
                val transportName = account.transport.protocolName
                val fromHeader = "<${account.sipUri}>;tag=$localTag"
                val toHeader = "<$normalizedUri>"

                val dialog = SipDialog(
                    callId = callId,
                    remoteUri = normalizedUri,
                    remoteDisplayName = displayName,
                    remoteTargetUri = normalizedUri,
                    fromHeader = fromHeader,
                    toHeader = toHeader,
                    localTag = localTag,
                    remoteTag = "",
                    lastInviteCSeq = cseq,
                    isIncoming = false,
                    account = account,
                    localRtpPort = localRtpPort
                )
                activeDialog = dialog

                val invite = buildInviteMessage(
                    account = account,
                    requestUri = normalizedUri,
                    fromHeader = fromHeader,
                    toHeader = toHeader,
                    callId = callId,
                    cseq = cseq,
                    sdpBody = sdpOffer
                )

                var response = sendInviteAndAwaitFinal(account, invite, cseq, info)

                // Handle 401/407 Digest Challenge on INVITE
                if (response != null && (response.statusCode == 401 || response.statusCode == 407)) {
                    sendAckForFailure(account, invite, response)
                    val isProxy = response.statusCode == 407
                    val chalHeader = response.getHeader(if (isProxy) "Proxy-Authenticate" else "WWW-Authenticate")
                    val challenge = chalHeader?.let { DigestAuth.parseChallenge(it, isProxy) }
                    if (challenge != null) {
                        val authValue = DigestAuth.buildAuthorizationHeader(
                            challenge = challenge,
                            username = account.effectiveAuthUser,
                            password = currentPassword,
                            method = "INVITE",
                            digestUri = normalizedUri
                        )
                        val cseq2 = cseqCounter.incrementAndGet()
                        dialog.lastInviteCSeq = cseq2
                        val authInvite = buildInviteMessage(
                            account = account,
                            requestUri = normalizedUri,
                            fromHeader = fromHeader,
                            toHeader = toHeader,
                            callId = callId,
                            cseq = cseq2,
                            sdpBody = sdpOffer
                        ).setHeader(
                            if (isProxy) "Proxy-Authorization" else "Authorization",
                            authValue
                        )
                        response = sendInviteAndAwaitFinal(account, authInvite, cseq2, info)
                    }
                }

                if (response == null) {
                    finishCallWithReason(dialog, 408, "408 Request Timeout (No answer or NAT/Firewall blocked)")
                    return@launch
                }

                if (response.statusCode in 200..299) {
                    val toHdr = response.toHeader.ifBlank { toHeader }
                    dialog.toHeader = toHdr
                    dialog.remoteTag = response.extractTag(toHdr).orEmpty()
                    val remoteContact = extractContactUri(response.contactHeader)
                    if (!remoteContact.isNullOrBlank()) {
                        // Rewrite target URI if contact is routable
                        dialog.remoteTargetUri = remoteContact
                    }

                    val remoteSdp = SdpCodec.parseAudioSdp(response.body)
                    if (remoteSdp == null) {
                        sendAckFor200(account, dialog, response)
                        finishCallWithReason(dialog, 488, "488 Not Acceptable (Invalid SDP media)")
                        return@launch
                    }

                    dialog.remoteMediaIp = remoteSdp.remoteIp
                    dialog.remoteMediaPort = remoteSdp.remotePort
                    dialog.negotiatedPayloadType = remoteSdp.payloadType
                    dialog.connectedAtMs = System.currentTimeMillis()

                    sendAckFor200(account, dialog, response)

                    audioRoutingManager.startCallAudio()
                    rtpEngine.start(
                        remoteIp = remoteSdp.remoteIp,
                        remotePort = remoteSdp.remotePort,
                        payloadType = remoteSdp.payloadType,
                        dtmfPayloadType = remoteSdp.telephoneEventPayloadType,
                        networkType = currentNetworkLabel,
                        baseRttMs = lastRttMs
                    )

                    startConnectedStateLoops(dialog, info)
                } else {
                    sendAckForFailure(account, invite, response)
                    finishCallWithReason(
                        dialog,
                        response.statusCode,
                        describeSipStatus(response.statusCode, response.reasonPhrase)
                    )
                }
            } catch (t: Throwable) {
                val dlg = activeDialog
                if (dlg != null) {
                    finishCallWithReason(dlg, 503, "Call Error: ${t.localizedMessage ?: t.javaClass.simpleName}")
                } else {
                    _callState.value = ActiveCallState.Ended(
                        info = info,
                        sipCode = 503,
                        reason = "Call Error: ${t.localizedMessage ?: t.javaClass.simpleName}",
                        durationSec = 0L
                    )
                }
            }
        }
    }

    fun answerIncomingCall() {
        val pending = pendingIncomingInvite ?: return
        val account = currentAccount ?: return
        pendingIncomingInvite = null

        scope.launch {
            try {
                val invite = pending.invite
                val localRtpPort = rtpEngine.prepareSocket()
                val rtpStun = StunClient.discoverPublicAddress(
                    stunServerSpec = account.stunServer,
                    existingSocket = rtpEngine.getSocket(),
                    timeoutMs = 1200
                )
                val mediaIp = rtpStun.mappedPublicIp ?: advertisedIp.ifBlank { StunClient.getBestLocalIpv4Address() }
                val mediaPort = rtpStun.mappedPublicPort ?: localRtpPort

                val offer = SdpCodec.parseAudioSdp(invite.body)
                val pt = offer?.payloadType ?: 0
                val answerSdp = SdpCodec.buildAudioSdp(
                    localOrPublicIp = mediaIp,
                    rtpPort = mediaPort,
                    preferredPayloads = listOf(pt),
                    direction = MediaDirection.SENDRECV
                )

                val okResp = SipMessage(false, statusCode = 200, reasonPhrase = "OK")
                invite.getHeaders("Via").forEach { okResp.addHeader("Via", it) }
                invite.getHeaders("Record-Route").forEach { okResp.addHeader("Record-Route", it) }
                okResp.addHeader("From", invite.fromHeader)
                okResp.addHeader("To", pending.toHeaderWithTag)
                okResp.addHeader("Call-ID", invite.callId)
                okResp.addHeader("CSeq", invite.getHeader("CSeq").orEmpty())
                okResp.addHeader(
                    "Contact",
                    "<sip:${account.username}@$advertisedIp:$advertisedSipPort;transport=${account.transport.protocolName.lowercase()}>"
                )
                okResp.addHeader("Content-Type", "application/sdp")
                val finalResp = okResp.copy(body = answerSdp)
                sendRawSip(account, finalResp.serialize())

                val remoteTarget = extractContactUri(invite.contactHeader) ?: pending.info.remoteUri
                val dialog = SipDialog(
                    callId = invite.callId,
                    remoteUri = pending.info.remoteUri,
                    remoteDisplayName = pending.info.remoteDisplayName,
                    remoteTargetUri = remoteTarget,
                    fromHeader = pending.toHeaderWithTag,
                    toHeader = invite.fromHeader,
                    localTag = pending.localTag,
                    remoteTag = invite.extractTag(invite.fromHeader).orEmpty(),
                    lastInviteCSeq = invite.cseqNumber,
                    isIncoming = true,
                    account = account,
                    connectedAtMs = System.currentTimeMillis(),
                    localRtpPort = localRtpPort,
                    remoteMediaIp = offer?.remoteIp ?: "",
                    remoteMediaPort = offer?.remotePort ?: 0,
                    negotiatedPayloadType = pt
                )
                activeDialog = dialog

                if (offer != null) {
                    audioRoutingManager.startCallAudio()
                    rtpEngine.start(
                        remoteIp = offer.remoteIp,
                        remotePort = offer.remotePort,
                        payloadType = pt,
                        dtmfPayloadType = offer.telephoneEventPayloadType,
                        networkType = currentNetworkLabel,
                        baseRttMs = lastRttMs
                    )
                }
                startConnectedStateLoops(dialog, pending.info)
            } catch (t: Throwable) {
                _callState.value = ActiveCallState.Ended(
                    info = pending.info,
                    sipCode = 500,
                    reason = "Answer failed: ${t.localizedMessage ?: "Error"}",
                    durationSec = 0L
                )
            }
        }
    }

    fun declineIncomingCall() {
        val pending = pendingIncomingInvite ?: return
        val account = currentAccount ?: return
        pendingIncomingInvite = null
        scope.launch {
            val resp = SipMessage(false, statusCode = 486, reasonPhrase = "Busy Here")
            pending.invite.getHeaders("Via").forEach { resp.addHeader("Via", it) }
            resp.addHeader("From", pending.invite.fromHeader)
            resp.addHeader("To", pending.toHeaderWithTag)
            resp.addHeader("Call-ID", pending.invite.callId)
            resp.addHeader("CSeq", pending.invite.getHeader("CSeq").orEmpty())
            runCatching { sendRawSip(account, resp.serialize()) }

            _callState.value = ActiveCallState.Ended(
                info = pending.info,
                sipCode = 486,
                reason = "Declined (486 Busy Here)",
                durationSec = 0L
            )
            onCallCompleted(
                CompletedCallSummary(
                    remoteUri = pending.info.remoteUri,
                    remoteDisplayName = pending.info.remoteDisplayName,
                    isIncoming = true,
                    accountLabel = account.label,
                    sipCode = 486,
                    reason = "Declined",
                    durationSec = 0L
                )
            )
        }
    }

    fun hangUpCall() {
        val pending = pendingIncomingInvite
        if (pending != null) {
            declineIncomingCall()
            return
        }

        val dlg = activeDialog
        val current = _callState.value
        if (dlg == null) {
            _callState.value = ActiveCallState.Idle
            return
        }

        scope.launch {
            if (current is ActiveCallState.Connecting || current is ActiveCallState.Ringing) {
                // Send CANCEL
                val cancel = SipMessage(true, method = "CANCEL", requestUri = dlg.remoteUri)
                    .addHeader(
                        "Via",
                        "SIP/2.0/${dlg.account.transport.protocolName} $advertisedIp:$advertisedSipPort;rport;branch=${randomBranch()}"
                    )
                    .addHeader("Max-Forwards", "70")
                    .addHeader("From", dlg.fromHeader)
                    .addHeader("To", dlg.toHeader)
                    .addHeader("Call-ID", dlg.callId)
                    .addHeader("CSeq", "${dlg.lastInviteCSeq} CANCEL")
                runCatching { sendRawSip(dlg.account, cancel.serialize()) }
                finishCallWithReason(dlg, 487, "Call Cancelled")
            } else {
                // Send BYE
                val cseq = cseqCounter.incrementAndGet()
                val bye = SipMessage(true, method = "BYE", requestUri = dlg.remoteTargetUri)
                    .addHeader(
                        "Via",
                        "SIP/2.0/${dlg.account.transport.protocolName} $advertisedIp:$advertisedSipPort;rport;branch=${randomBranch()}"
                    )
                    .addHeader("Max-Forwards", "70")
                    .addHeader("From", dlg.fromHeader)
                    .addHeader("To", dlg.toHeader)
                    .addHeader("Call-ID", dlg.callId)
                    .addHeader("CSeq", "$cseq BYE")
                runCatching { sendRawSip(dlg.account, bye.serialize()) }
                finishCallWithReason(dlg, 200, "Call Ended (Local Hangup)")
            }
        }
    }

    fun toggleMute() {
        val dlg = activeDialog ?: return
        dlg.isMuted = !dlg.isMuted
        rtpEngine.setMuted(dlg.isMuted)
        emitConnectedSnapshot(dlg)
    }

    fun toggleHold() {
        val dlg = activeDialog ?: return
        dlg.isOnHold = !dlg.isOnHold
        rtpEngine.setOnHold(dlg.isOnHold)
        emitConnectedSnapshot(dlg)

        scope.launch {
            val direction = if (dlg.isOnHold) MediaDirection.SENDONLY else MediaDirection.SENDRECV
            sendReInvite(dlg, direction)
        }
    }

    fun setAudioRoute(route: AudioRoute) {
        audioRoutingManager.setAudioRoute(route)
        activeDialog?.let { emitConnectedSnapshot(it) }
    }

    fun sendDtmf(digit: Char) {
        val dlg = activeDialog ?: return
        dlg.dtmfHistory += digit
        rtpEngine.sendDtmf(digit)
        emitConnectedSnapshot(dlg)

        // Also send SIP INFO DTMF relay for gateways without RFC 4733
        scope.launch {
            val cseq = cseqCounter.incrementAndGet()
            val body = "Signal=$digit\r\nDuration=160\r\n"
            val infoMsg = SipMessage(true, method = "INFO", requestUri = dlg.remoteTargetUri)
                .addHeader(
                    "Via",
                    "SIP/2.0/${dlg.account.transport.protocolName} $advertisedIp:$advertisedSipPort;rport;branch=${randomBranch()}"
                )
                .addHeader("Max-Forwards", "70")
                .addHeader("From", dlg.fromHeader)
                .addHeader("To", dlg.toHeader)
                .addHeader("Call-ID", dlg.callId)
                .addHeader("CSeq", "$cseq INFO")
                .addHeader("Content-Type", "application/dtmf-relay")
                .copy(body = body)
            runCatching { sendRawSip(dlg.account, infoMsg.serialize()) }
        }
    }

    fun dismissEndedCall() {
        if (_callState.value is ActiveCallState.Ended) {
            _callState.value = ActiveCallState.Idle
        }
    }

    private suspend fun recoverActiveCallMedia(dlg: SipDialog) {
        try {
            val sock = rtpEngine.getSocket()
            val stun = StunClient.discoverPublicAddress(
                stunServerSpec = dlg.account.stunServer,
                existingSocket = sock,
                timeoutMs = 1400
            )
            val newIp = stun.mappedPublicIp ?: advertisedIp.ifBlank { StunClient.getBestLocalIpv4Address() }
            val newPort = stun.mappedPublicPort ?: sock?.localPort ?: dlg.localRtpPort

            dlg.sdpVersion++
            val sdp = SdpCodec.buildAudioSdp(
                localOrPublicIp = newIp,
                rtpPort = newPort,
                sessionVersion = dlg.sdpVersion,
                preferredPayloads = listOf(dlg.negotiatedPayloadType),
                direction = if (dlg.isOnHold) MediaDirection.SENDONLY else MediaDirection.SENDRECV
            )
            val cseq = cseqCounter.incrementAndGet()
            val reInvite = buildInviteMessage(
                account = dlg.account,
                requestUri = dlg.remoteTargetUri,
                fromHeader = dlg.fromHeader,
                toHeader = dlg.toHeader,
                callId = dlg.callId,
                cseq = cseq,
                sdpBody = sdp
            )
            val resp = sendAndWaitFinalResponse(dlg.account, reInvite, "$cseq:INVITE", timeoutMs = 4500L)
            if (resp != null && resp.statusCode in 200..299) {
                sendAckFor200(dlg.account, dlg, resp)
                val updatedSdp = SdpCodec.parseAudioSdp(resp.body)
                if (updatedSdp != null) {
                    dlg.remoteMediaIp = updatedSdp.remoteIp
                    dlg.remoteMediaPort = updatedSdp.remotePort
                    rtpEngine.updateRemoteEndpoint(updatedSdp.remoteIp, updatedSdp.remotePort, currentNetworkLabel)
                }
            }
            emitConnectedSnapshot(dlg)
        } catch (_: Throwable) {
            emitConnectedSnapshot(dlg)
        }
    }

    private suspend fun sendReInvite(dlg: SipDialog, direction: MediaDirection) {
        val sock = rtpEngine.getSocket()
        val mediaIp = advertisedIp.ifBlank { StunClient.getBestLocalIpv4Address() }
        val mediaPort = sock?.localPort ?: dlg.localRtpPort
        dlg.sdpVersion++
        val sdp = SdpCodec.buildAudioSdp(
            localOrPublicIp = mediaIp,
            rtpPort = mediaPort,
            sessionVersion = dlg.sdpVersion,
            preferredPayloads = listOf(dlg.negotiatedPayloadType),
            direction = direction
        )
        val cseq = cseqCounter.incrementAndGet()
        val msg = buildInviteMessage(
            account = dlg.account,
            requestUri = dlg.remoteTargetUri,
            fromHeader = dlg.fromHeader,
            toHeader = dlg.toHeader,
            callId = dlg.callId,
            cseq = cseq,
            sdpBody = sdp
        )
        val resp = sendAndWaitFinalResponse(dlg.account, msg, "$cseq:INVITE", timeoutMs = 4000L)
        if (resp != null && resp.statusCode in 200..299) {
            sendAckFor200(dlg.account, dlg, resp)
        }
    }

    private fun startConnectedStateLoops(dlg: SipDialog, info: ActiveCallInfo) {
        callTimerJob?.cancel()
        qualityBridgeJob?.cancel()
        emitConnectedSnapshot(dlg)

        callTimerJob = scope.launch {
            while (isActive && activeDialog?.callId == dlg.callId) {
                delay(1000L)
                emitConnectedSnapshot(dlg)
            }
        }
        qualityBridgeJob = scope.launch {
            rtpEngine.quality.collect {
                if (activeDialog?.callId == dlg.callId) {
                    emitConnectedSnapshot(dlg)
                }
            }
        }
    }

    private fun emitConnectedSnapshot(dlg: SipDialog) {
        val dur = ((System.currentTimeMillis() - dlg.connectedAtMs) / 1000L).coerceAtLeast(0L)
        _callState.value = ActiveCallState.Connected(
            info = buildCallInfo(dlg),
            durationSec = dur,
            isMuted = dlg.isMuted,
            isOnHold = dlg.isOnHold,
            audioRoute = audioRoutingManager.activeRoute.value,
            availableRoutes = audioRoutingManager.availableRoutes.value,
            quality = rtpEngine.quality.value,
            dtmfHistory = dlg.dtmfHistory
        )
    }

    private fun finishCallWithReason(dlg: SipDialog, sipCode: Int, reason: String) {
        callTimerJob?.cancel()
        callTimerJob = null
        qualityBridgeJob?.cancel()
        qualityBridgeJob = null
        rtpEngine.stop()
        audioRoutingManager.stopCallAudio()

        val durationSec = if (dlg.connectedAtMs > 0L) {
            ((System.currentTimeMillis() - dlg.connectedAtMs) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }
        val info = buildCallInfo(dlg)
        activeDialog = null
        _callState.value = ActiveCallState.Ended(
            info = info,
            sipCode = sipCode,
            reason = reason,
            durationSec = durationSec
        )
        onCallCompleted(
            CompletedCallSummary(
                remoteUri = dlg.remoteUri,
                remoteDisplayName = dlg.remoteDisplayName,
                isIncoming = dlg.isIncoming,
                accountLabel = dlg.account.label,
                sipCode = sipCode,
                reason = reason,
                durationSec = durationSec
            )
        )
    }

    private fun buildCallInfo(dlg: SipDialog): ActiveCallInfo = ActiveCallInfo(
        callId = dlg.callId,
        remoteUri = dlg.remoteUri,
        remoteDisplayName = dlg.remoteDisplayName,
        accountLabel = dlg.account.label,
        transport = dlg.account.transport,
        isIncoming = dlg.isIncoming,
        startedAtMs = if (dlg.connectedAtMs > 0L) dlg.connectedAtMs else System.currentTimeMillis()
    )

    private fun buildInviteMessage(
        account: SipAccount,
        requestUri: String,
        fromHeader: String,
        toHeader: String,
        callId: String,
        cseq: Int,
        sdpBody: String
    ): SipMessage {
        val transportName = account.transport.protocolName
        return SipMessage(true, method = "INVITE", requestUri = requestUri)
            .addHeader("Via", "SIP/2.0/$transportName $advertisedIp:$advertisedSipPort;rport;branch=${randomBranch()}")
            .addHeader("Max-Forwards", "70")
            .addHeader("From", fromHeader)
            .addHeader("To", toHeader)
            .addHeader("Call-ID", callId)
            .addHeader("CSeq", "$cseq INVITE")
            .addHeader(
                "Contact",
                "<sip:${account.username}@$advertisedIp:$advertisedSipPort;transport=${transportName.lowercase()}>"
            )
            .addHeader("Allow", "INVITE, ACK, CANCEL, BYE, OPTIONS, INFO")
            .addHeader("Content-Type", "application/sdp")
            .addHeader("User-Agent", "HACalling/1.0 Android")
            .copy(body = sdpBody)
    }

    private fun sendAckFor200(account: SipAccount, dlg: SipDialog, okResponse: SipMessage) {
        val cseqNum = okResponse.cseqNumber.takeIf { it > 0 } ?: dlg.lastInviteCSeq
        val ack = SipMessage(true, method = "ACK", requestUri = dlg.remoteTargetUri)
            .addHeader(
                "Via",
                "SIP/2.0/${account.transport.protocolName} $advertisedIp:$advertisedSipPort;rport;branch=${randomBranch()}"
            )
            .addHeader("Max-Forwards", "70")
            .addHeader("From", dlg.fromHeader)
            .addHeader("To", dlg.toHeader)
            .addHeader("Call-ID", dlg.callId)
            .addHeader("CSeq", "$cseqNum ACK")
        runCatching { sendRawSip(account, ack.serialize()) }
    }

    private fun sendAckForFailure(account: SipAccount, invite: SipMessage, resp: SipMessage) {
        val ack = SipMessage(true, method = "ACK", requestUri = invite.requestUri)
            .addHeader("Via", invite.getHeader("Via").orEmpty())
            .addHeader("Max-Forwards", "70")
            .addHeader("From", invite.fromHeader)
            .addHeader("To", resp.toHeader.ifBlank { invite.toHeader })
            .addHeader("Call-ID", invite.callId)
            .addHeader("CSeq", "${invite.cseqNumber} ACK")
        runCatching { sendRawSip(account, ack.serialize()) }
    }

    private suspend fun sendAndWaitFinalResponse(
        account: SipAccount,
        msg: SipMessage,
        txKey: String,
        timeoutMs: Long = 6500L
    ): SipMessage? {
        val deferred = CompletableDeferred<SipMessage>()
        pendingResponses[txKey] = deferred
        val bytes = msg.serialize()
        sendRawSip(account, bytes)

        // For UDP, apply RFC 3261 T1 retransmission if no response arrives promptly
        val retransmitJob = if (account.transport == SipTransport.UDP) {
            scope.launch {
                var interval = 500L
                while (isActive && !deferred.isCompleted) {
                    delay(interval)
                    if (!deferred.isCompleted) {
                        runCatching { sendRawSip(account, bytes) }
                        interval = (interval * 2).coerceAtMost(2000L)
                    }
                }
            }
        } else null

        val result = withTimeoutOrNull(timeoutMs) { deferred.await() }
        retransmitJob?.cancel()
        pendingResponses.remove(txKey)
        return result
    }

    private suspend fun sendInviteAndAwaitFinal(
        account: SipAccount,
        invite: SipMessage,
        cseq: Int,
        info: ActiveCallInfo
    ): SipMessage? {
        val txKey = "$cseq:INVITE"
        val deferred = CompletableDeferred<SipMessage>()
        pendingResponses[txKey] = deferred
        val bytes = invite.serialize()
        sendRawSip(account, bytes)

        val retransmitJob = if (account.transport == SipTransport.UDP) {
            scope.launch {
                var interval = 600L
                while (isActive && !deferred.isCompleted && _callState.value is ActiveCallState.Connecting) {
                    delay(interval)
                    if (!deferred.isCompleted && _callState.value is ActiveCallState.Connecting) {
                        runCatching { sendRawSip(account, bytes) }
                        interval = (interval * 2).coerceAtMost(2400L)
                    }
                }
            }
        } else null

        val result = withTimeoutOrNull(32000L) { deferred.await() }
        retransmitJob?.cancel()
        pendingResponses.remove(txKey)
        return result
    }

    private fun sendRawSip(account: SipAccount, bytes: ByteArray) {
        when (account.transport) {
            SipTransport.UDP -> {
                val sock = udpSocket ?: throw IllegalStateException("UDP socket closed")
                val addr = InetAddress.getByName(account.targetHost)
                sock.send(DatagramPacket(bytes, bytes.size, addr, account.targetPort))
            }
            SipTransport.TCP, SipTransport.TLS -> {
                val out = streamOut ?: throw IllegalStateException("Stream socket closed")
                synchronized(out) {
                    out.write(bytes)
                    out.flush()
                }
            }
        }
    }

    private fun runUdpReader(sock: DatagramSocket) {
        val buf = ByteArray(8192)
        val packet = DatagramPacket(buf, buf.size)
        while (!sock.isClosed) {
            try {
                sock.receive(packet)
                if (packet.length <= 4) continue // Ignore CRLF keep-alive
                val msg = SipMessage.parse(buf, packet.length) ?: continue
                handleIncomingSipMessage(msg)
            } catch (_: Throwable) {
                if (sock.isClosed) break
            }
        }
    }

    private fun runStreamReader(input: InputStream) {
        while (true) {
            val msg = SipMessage.readFromStream(input) ?: break
            handleIncomingSipMessage(msg)
        }
        val acct = currentAccount
        if (acct != null && _registrationState.value is SipRegistrationState.Registered) {
            _registrationState.value = SipRegistrationState.Reconnecting("Stream closed — reconnecting...")
            scope.launch {
                delay(1500)
                performConnectAndRegister(acct, currentPassword, isRecovery = true)
            }
        }
    }

    private fun handleIncomingSipMessage(msg: SipMessage) {
        if (!msg.isRequest) {
            val key = "${msg.cseqNumber}:${msg.cseqMethod}"
            if (msg.statusCode in 100..199) {
                if (msg.cseqMethod == "INVITE" && (msg.statusCode == 180 || msg.statusCode == 183)) {
                    val dlg = activeDialog
                    if (dlg != null && dlg.callId == msg.callId) {
                        _callState.value = ActiveCallState.Ringing(buildCallInfo(dlg), isIncoming = false)
                    }
                }
                return
            }
            pendingResponses[key]?.complete(msg)
            return
        }

        val account = currentAccount ?: return
        when (msg.method.uppercase()) {
            "OPTIONS" -> {
                val resp = SipMessage(false, statusCode = 200, reasonPhrase = "OK")
                msg.getHeaders("Via").forEach { resp.addHeader("Via", it) }
                resp.addHeader("From", msg.fromHeader)
                resp.addHeader("To", msg.toHeader)
                resp.addHeader("Call-ID", msg.callId)
                resp.addHeader("CSeq", msg.getHeader("CSeq").orEmpty())
                resp.addHeader("Allow", "INVITE, ACK, CANCEL, BYE, OPTIONS, INFO")
                runCatching { sendRawSip(account, resp.serialize()) }
            }
            "INVITE" -> {
                val current = _callState.value
                if (current !is ActiveCallState.Idle && current !is ActiveCallState.Ended) {
                    val busy = SipMessage(false, statusCode = 486, reasonPhrase = "Busy Here")
                    msg.getHeaders("Via").forEach { busy.addHeader("Via", it) }
                    busy.addHeader("From", msg.fromHeader)
                    busy.addHeader("To", "${msg.toHeader};tag=${randomTag()}")
                    busy.addHeader("Call-ID", msg.callId)
                    busy.addHeader("CSeq", msg.getHeader("CSeq").orEmpty())
                    runCatching { sendRawSip(account, busy.serialize()) }
                    return
                }

                // Send 100 Trying & 180 Ringing immediately
                val trying = SipMessage(false, statusCode = 100, reasonPhrase = "Trying")
                msg.getHeaders("Via").forEach { trying.addHeader("Via", it) }
                trying.addHeader("From", msg.fromHeader)
                trying.addHeader("To", msg.toHeader)
                trying.addHeader("Call-ID", msg.callId)
                trying.addHeader("CSeq", msg.getHeader("CSeq").orEmpty())
                runCatching { sendRawSip(account, trying.serialize()) }

                val localTag = randomTag()
                val toWithTag = if (msg.extractTag(msg.toHeader) != null) {
                    msg.toHeader
                } else {
                    "${msg.toHeader};tag=$localTag"
                }

                val ringing = SipMessage(false, statusCode = 180, reasonPhrase = "Ringing")
                msg.getHeaders("Via").forEach { ringing.addHeader("Via", it) }
                ringing.addHeader("From", msg.fromHeader)
                ringing.addHeader("To", toWithTag)
                ringing.addHeader("Call-ID", msg.callId)
                ringing.addHeader("CSeq", msg.getHeader("CSeq").orEmpty())
                runCatching { sendRawSip(account, ringing.serialize()) }

                val callerUri = extractContactUri(msg.fromHeader) ?: msg.fromHeader
                val display = Regex("^\"?([^\"<]+)\"?\\s*<").find(msg.fromHeader)?.groupValues?.getOrNull(1)?.trim()
                val info = ActiveCallInfo(
                    callId = msg.callId,
                    remoteUri = callerUri,
                    remoteDisplayName = display,
                    accountLabel = account.label,
                    transport = account.transport,
                    isIncoming = true,
                    startedAtMs = System.currentTimeMillis()
                )
                pendingIncomingInvite = IncomingInviteContext(
                    invite = msg,
                    info = info,
                    localTag = localTag,
                    toHeaderWithTag = toWithTag
                )
                _callState.value = ActiveCallState.Ringing(info, isIncoming = true)
            }
            "CANCEL" -> {
                val pending = pendingIncomingInvite
                if (pending != null && pending.invite.callId == msg.callId) {
                    pendingIncomingInvite = null
                    val ok = SipMessage(false, statusCode = 200, reasonPhrase = "OK")
                    msg.getHeaders("Via").forEach { ok.addHeader("Via", it) }
                    ok.addHeader("From", msg.fromHeader)
                    ok.addHeader("To", pending.toHeaderWithTag)
                    ok.addHeader("Call-ID", msg.callId)
                    ok.addHeader("CSeq", msg.getHeader("CSeq").orEmpty())
                    runCatching { sendRawSip(account, ok.serialize()) }

                    _callState.value = ActiveCallState.Ended(
                        info = pending.info,
                        sipCode = 487,
                        reason = "Caller Cancelled",
                        durationSec = 0L
                    )
                    onCallCompleted(
                        CompletedCallSummary(
                            remoteUri = pending.info.remoteUri,
                            remoteDisplayName = pending.info.remoteDisplayName,
                            isIncoming = true,
                            accountLabel = account.label,
                            sipCode = 487,
                            reason = "Missed / Cancelled",
                            durationSec = 0L
                        )
                    )
                }
            }
            "BYE" -> {
                val ok = SipMessage(false, statusCode = 200, reasonPhrase = "OK")
                msg.getHeaders("Via").forEach { ok.addHeader("Via", it) }
                ok.addHeader("From", msg.fromHeader)
                ok.addHeader("To", msg.toHeader)
                ok.addHeader("Call-ID", msg.callId)
                ok.addHeader("CSeq", msg.getHeader("CSeq").orEmpty())
                runCatching { sendRawSip(account, ok.serialize()) }

                val dlg = activeDialog
                if (dlg != null && dlg.callId == msg.callId) {
                    finishCallWithReason(dlg, 200, "Call Ended (Remote Hangup)")
                }
            }
        }
    }

    private fun startKeepAliveLoop(account: SipAccount) {
        keepAliveJob?.cancel()
        val intervalMs = account.keepAliveIntervalSec.coerceIn(10, 120) * 1000L
        keepAliveJob = scope.launch {
            val keepAliveBytes = "\r\n\r\n".toByteArray(Charsets.UTF_8)
            while (isActive) {
                delay(intervalMs)
                runCatching {
                    sendRawSip(account, keepAliveBytes)
                    val cur = _registrationState.value
                    if (cur is SipRegistrationState.Registered) {
                        _registrationState.value = cur.copy(lastKeepAliveMs = System.currentTimeMillis())
                    }
                }
            }
        }
    }

    private fun startRegistrationRefreshLoop(account: SipAccount, password: String, expiresSec: Int) {
        registerRefreshJob?.cancel()
        val refreshDelayMs = ((expiresSec * 0.65).toLong().coerceAtLeast(30L)) * 1000L
        registerRefreshJob = scope.launch {
            while (isActive) {
                delay(refreshDelayMs)
                val resp = runCatching { sendRegisterRequest(account, password, null) }.getOrNull()
                if (resp != null && resp.statusCode in 200..299) {
                    val now = System.currentTimeMillis()
                    val newExp = resp.extractContactExpires() ?: expiresSec
                    _registrationState.value = SipRegistrationState.Registered(
                        accountId = account.id,
                        accountUri = account.sipUri,
                        transport = account.transport,
                        publicIp = advertisedIp,
                        publicPort = advertisedSipPort,
                        rttMs = lastRttMs,
                        expiresAtMs = now + newExp * 1000L,
                        lastKeepAliveMs = now
                    )
                } else {
                    performConnectAndRegister(account, password, isRecovery = true)
                    break
                }
            }
        }
    }

    private fun normalizeTargetSipUri(input: String, defaultDomain: String): String {
        val trimmed = input.trim()
        return when {
            trimmed.startsWith("sip:", ignoreCase = true) -> trimmed
            trimmed.contains("@") -> "sip:$trimmed"
            else -> "sip:$trimmed@$defaultDomain"
        }
    }

    private fun extractContactUri(header: String): String? {
        val match = Regex("<(sips?:[^>]+)>", RegexOption.IGNORE_CASE).find(header)
        if (match != null) return match.groupValues[1]
        val bare = Regex("(sips?:[^;\\s>]+)", RegexOption.IGNORE_CASE).find(header)
        return bare?.groupValues?.getOrNull(1)
    }

    private fun describeSipStatus(code: Int, reason: String): String = when (code) {
        401, 407 -> "$code Auth Failed — Verify SIP Username & Password"
        403 -> "403 Forbidden — Account rejected by SIP server"
        404 -> "404 Not Found — Extension or number does not exist"
        408 -> "408 Timeout — Server unreachable (Check Port/NAT/Firewall)"
        480 -> "480 Temporarily Unavailable — Recipient offline"
        486 -> "486 Busy Here — Line is busy"
        487 -> "487 Request Terminated"
        488 -> "488 Not Acceptable — Audio codec mismatch"
        500, 502, 503 -> "$code Server Error — $reason"
        else -> "$code $reason".trim()
    }

    private fun randomTag(): String = UUID.randomUUID().toString().replace("-", "").take(10)
    private fun randomBranch(): String = "z9hG4bK${UUID.randomUUID().toString().replace("-", "").take(12)}"
}
