package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import com.example.model.AudioRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages Android AudioFocus, MODE_IN_COMMUNICATION, and clean audio routing
 * across Earpiece, Speaker, Bluetooth SCO/LE, and Wired Headset.
 */
class AudioRoutingManager(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _activeRoute = MutableStateFlow(AudioRoute.EARPIECE)
    val activeRoute: StateFlow<AudioRoute> = _activeRoute.asStateFlow()

    private val _availableRoutes = MutableStateFlow(setOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER))
    val availableRoutes: StateFlow<Set<AudioRoute>> = _availableRoutes.asStateFlow()

    private var focusRequest: AudioFocusRequest? = null
    private var focusActive = false
    private var receiverRegistered = false

    private val audioStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            refreshAvailableRoutes()
        }
    }

    fun startCallAudio() {
        requestVoiceAudioFocus()
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        registerDeviceReceiver()
        refreshAvailableRoutes()

        val initialRoute = when {
            _availableRoutes.value.contains(AudioRoute.BLUETOOTH) -> AudioRoute.BLUETOOTH
            _availableRoutes.value.contains(AudioRoute.WIRED_HEADSET) -> AudioRoute.WIRED_HEADSET
            else -> AudioRoute.EARPIECE
        }
        setAudioRoute(initialRoute)
    }

    fun stopCallAudio() {
        unregisterDeviceReceiver()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager.clearCommunicationDevice() }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                audioManager.isSpeakerphoneOn = false
                audioManager.stopBluetoothSco()
                audioManager.isBluetoothScoOn = false
            }
        }
        audioManager.mode = AudioManager.MODE_NORMAL
        abandonVoiceAudioFocus()
        _activeRoute.value = AudioRoute.EARPIECE
    }

    fun setAudioRoute(route: AudioRoute) {
        refreshAvailableRoutes()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = audioManager.availableCommunicationDevices
            val targetDevice = when (route) {
                AudioRoute.SPEAKER -> devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                AudioRoute.BLUETOOTH -> devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                }
                AudioRoute.WIRED_HEADSET -> devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                AudioRoute.EARPIECE -> devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
            }
            if (targetDevice != null) {
                audioManager.setCommunicationDevice(targetDevice)
                _activeRoute.value = route
            } else if (route == AudioRoute.SPEAKER) {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = true
                _activeRoute.value = AudioRoute.SPEAKER
            } else {
                audioManager.clearCommunicationDevice()
                _activeRoute.value = AudioRoute.EARPIECE
            }
        } else {
            @Suppress("DEPRECATION")
            when (route) {
                AudioRoute.SPEAKER -> {
                    audioManager.stopBluetoothSco()
                    audioManager.isBluetoothScoOn = false
                    audioManager.isSpeakerphoneOn = true
                    _activeRoute.value = AudioRoute.SPEAKER
                }
                AudioRoute.BLUETOOTH -> {
                    audioManager.isSpeakerphoneOn = false
                    audioManager.startBluetoothSco()
                    audioManager.isBluetoothScoOn = true
                    _activeRoute.value = AudioRoute.BLUETOOTH
                }
                AudioRoute.WIRED_HEADSET, AudioRoute.EARPIECE -> {
                    audioManager.stopBluetoothSco()
                    audioManager.isBluetoothScoOn = false
                    audioManager.isSpeakerphoneOn = false
                    _activeRoute.value = route
                }
            }
        }
    }

    fun refreshAvailableRoutes() {
        val routes = mutableSetOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = audioManager.availableCommunicationDevices
            devices.forEach { dev ->
                when (dev.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_SPEAKER -> routes.add(AudioRoute.BLUETOOTH)
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET -> routes.add(AudioRoute.WIRED_HEADSET)
                }
            }
        } else {
            val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            outputs.forEach { dev ->
                when (dev.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> routes.add(AudioRoute.BLUETOOTH)
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET -> routes.add(AudioRoute.WIRED_HEADSET)
                }
            }
        }
        _availableRoutes.value = routes
    }

    private fun requestVoiceAudioFocus() {
        if (focusActive) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener { /* Keep call audio active; handle ducking gracefully */ }
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                null,
                AudioManager.STREAM_VOICE_CALL,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
            )
        }
        focusActive = true
    }

    private fun abandonVoiceAudioFocus() {
        if (!focusActive) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
        focusActive = false
    }

    private fun registerDeviceReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_HEADSET_PLUG)
            addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(audioStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(audioStateReceiver, filter)
            }
            receiverRegistered = true
        }
    }

    private fun unregisterDeviceReceiver() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(audioStateReceiver) }
        receiverRegistered = false
    }
}
