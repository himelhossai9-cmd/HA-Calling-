package com.example.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address

data class NetworkSnapshot(
    val isConnected: Boolean = true,
    val transportLabel: String = "Checking...",
    val localIpv4: String = ""
)

/**
 * Monitors Wi-Fi <-> Mobile Data (e.g. Teletalk) handoffs and IP changes
 * so the SIP engine immediately re-registers and recovers active RTP calls.
 */
class NetworkMonitor(context: Context) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _snapshot = MutableStateFlow(readCurrentSnapshot())
    val snapshot: StateFlow<NetworkSnapshot> = _snapshot.asStateFlow()

    private val _networkChangedEvents = MutableSharedFlow<NetworkSnapshot>(extraBufferCapacity = 8)
    val networkChangedEvents: SharedFlow<NetworkSnapshot> = _networkChangedEvents.asSharedFlow()

    private var registered = false
    private var lastSignature: String = ""

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            emitIfChanged()
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            emitIfChanged()
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            emitIfChanged()
        }

        override fun onLost(network: Network) {
            emitIfChanged()
        }
    }

    fun start() {
        if (registered) return
        lastSignature = signatureOf(readCurrentSnapshot())
        runCatching {
            connectivityManager.registerDefaultNetworkCallback(callback)
            registered = true
        }
    }

    fun stop() {
        if (!registered) return
        runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        registered = false
    }

    private fun emitIfChanged() {
        val current = readCurrentSnapshot()
        _snapshot.value = current
        val sig = signatureOf(current)
        if (sig != lastSignature) {
            lastSignature = sig
            _networkChangedEvents.tryEmit(current)
        }
    }

    private fun signatureOf(s: NetworkSnapshot): String =
        "${s.isConnected}|${s.transportLabel}|${s.localIpv4}"

    fun readCurrentSnapshot(): NetworkSnapshot {
        return try {
            val activeNet = connectivityManager.activeNetwork
            val caps = if (activeNet != null) connectivityManager.getNetworkCapabilities(activeNet) else null
            val props = if (activeNet != null) connectivityManager.getLinkProperties(activeNet) else null

            val connected = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            val label = when {
                !connected -> "Offline"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "Network"
            }
            val ipv4 = props?.linkAddresses
                ?.mapNotNull { it.address as? Inet4Address }
                ?.firstOrNull { !it.isLoopbackAddress }
                ?.hostAddress.orEmpty()

            NetworkSnapshot(
                isConnected = connected,
                transportLabel = label,
                localIpv4 = ipv4
            )
        } catch (_: Throwable) {
            NetworkSnapshot(isConnected = true, transportLabel = "Network", localIpv4 = "")
        }
    }
}
