package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.NexCallApp
import com.example.R
import com.example.model.ActiveCallState
import com.example.model.AudioRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service keeping active SIP VoIP calls alive across screen lock,
 * Doze mode, and background transitions using PARTIAL_WAKE_LOCK, WifiLock,
 * and persistent call notifications with quick actions.
 */
class SipCallService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateObserverJob: Job? = null

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var isForegroundActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        observeCallState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as NexCallApp
        when (intent?.action) {
            ACTION_HANGUP -> app.sipEngine.hangUpCall()
            ACTION_ANSWER -> app.sipEngine.answerIncomingCall()
            ACTION_DECLINE -> app.sipEngine.declineIncomingCall()
            ACTION_TOGGLE_MUTE -> app.sipEngine.toggleMute()
            ACTION_TOGGLE_SPEAKER -> {
                val cur = app.audioRoutingManager.activeRoute.value
                val next = if (cur == AudioRoute.SPEAKER) AudioRoute.EARPIECE else AudioRoute.SPEAKER
                app.sipEngine.setAudioRoute(next)
            }
            ACTION_START_CALL_GUARD -> {
                updateForegroundForState(app.sipEngine.callState.value)
            }
        }
        return START_STICKY
    }

    private fun observeCallState() {
        val app = application as NexCallApp
        stateObserverJob?.cancel()
        stateObserverJob = serviceScope.launch {
            app.sipEngine.callState.collect { state ->
                updateForegroundForState(state)
            }
        }
    }

    private fun updateForegroundForState(state: ActiveCallState) {
        when (state) {
            is ActiveCallState.Connecting,
            is ActiveCallState.Ringing,
            is ActiveCallState.Connected,
            is ActiveCallState.Reconnecting -> {
                acquireLocks()
                promoteToForeground(buildCallNotification(state))
            }
            is ActiveCallState.Idle,
            is ActiveCallState.Ended -> {
                releaseLocks()
                if (isForegroundActive) {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    isForegroundActive = false
                }
            }
        }
    }

    private fun promoteToForeground(notification: Notification) {
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val fgsType = if (hasMic) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                }
                ServiceCompat.startForeground(this, CALL_NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(CALL_NOTIFICATION_ID, notification)
            }
            isForegroundActive = true
        } catch (_: Throwable) {
            try {
                startForeground(CALL_NOTIFICATION_ID, notification)
                isForegroundActive = true
            } catch (_: Throwable) {
            }
        }
    }

    private fun buildCallNotification(state: ActiveCallState): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_CALLS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        when (state) {
            is ActiveCallState.Connecting -> {
                builder.setContentTitle(state.info.remoteDisplayName ?: state.info.remoteUri)
                builder.setContentText("Connecting via ${state.info.accountLabel} (${state.info.transport.protocolName})...")
                builder.addAction(0, "End Call", serviceActionPendingIntent(ACTION_HANGUP, 101))
            }
            is ActiveCallState.Ringing -> {
                builder.setContentTitle(state.info.remoteDisplayName ?: state.info.remoteUri)
                if (state.isIncoming) {
                    builder.setContentText("Incoming SIP Call • ${state.info.accountLabel}")
                    builder.setFullScreenIntent(openAppIntent, true)
                    builder.addAction(0, "Answer", serviceActionPendingIntent(ACTION_ANSWER, 102))
                    builder.addAction(0, "Decline", serviceActionPendingIntent(ACTION_DECLINE, 103))
                } else {
                    builder.setContentText("Ringing • ${state.info.accountLabel}")
                    builder.addAction(0, "Cancel", serviceActionPendingIntent(ACTION_HANGUP, 101))
                }
            }
            is ActiveCallState.Connected -> {
                val mins = state.durationSec / 60
                val secs = state.durationSec % 60
                val timer = "%02d:%02d".format(mins, secs)
                val muteLabel = if (state.isMuted) "Unmute" else "Mute"
                val spkLabel = if (state.audioRoute == AudioRoute.SPEAKER) "Earpiece" else "Speaker"
                builder.setContentTitle(state.info.remoteDisplayName ?: state.info.remoteUri)
                builder.setContentText(
                    "SIP Active ($timer) • ${state.quality.level.label} (${state.quality.networkType})"
                )
                builder.addAction(0, muteLabel, serviceActionPendingIntent(ACTION_TOGGLE_MUTE, 104))
                builder.addAction(0, spkLabel, serviceActionPendingIntent(ACTION_TOGGLE_SPEAKER, 105))
                builder.addAction(0, "End", serviceActionPendingIntent(ACTION_HANGUP, 101))
            }
            is ActiveCallState.Reconnecting -> {
                builder.setContentTitle(state.info.remoteDisplayName ?: state.info.remoteUri)
                builder.setContentText(state.reason)
                builder.addAction(0, "End Call", serviceActionPendingIntent(ACTION_HANGUP, 101))
            }
            else -> {
                builder.setContentTitle("HA Calling")
                builder.setContentText("SIP service active")
            }
        }
        return builder.build()
    }

    private fun serviceActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, SipCallService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hacalling:sip_call_wakelock")
                    .apply { setReferenceCounted(false) }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L) // Max 4h safety timeout
            }
        } catch (_: Throwable) {
        }

        try {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "hacalling:sip_wifilock")
                    .apply { setReferenceCounted(false) }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (_: Throwable) {
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val callChannel = NotificationChannel(
                CHANNEL_CALLS,
                getString(R.string.notification_channel_calls_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.notification_channel_calls_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(callChannel)
        }
    }

    override fun onDestroy() {
        releaseLocks()
        stateObserverJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_CALLS = "ha_calling_active_calls"
        private const val CALL_NOTIFICATION_ID = 7001

        const val ACTION_START_CALL_GUARD = "com.example.action.START_CALL_GUARD"
        const val ACTION_HANGUP = "com.example.action.HANGUP"
        const val ACTION_ANSWER = "com.example.action.ANSWER"
        const val ACTION_DECLINE = "com.example.action.DECLINE"
        const val ACTION_TOGGLE_MUTE = "com.example.action.TOGGLE_MUTE"
        const val ACTION_TOGGLE_SPEAKER = "com.example.action.TOGGLE_SPEAKER"

        fun startCallGuard(context: Context) {
            val intent = Intent(context, SipCallService::class.java).apply {
                action = ACTION_START_CALL_GUARD
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }
}
