package com.example.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.example.FolioContainer
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class FolioAudioService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var isInForeground = false

    private val coordinator: FolioAudioCoordinator
        get() = FolioContainer.getInstance(applicationContext).audioCoordinator

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        initMediaSession()
        observeAudioSummary()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_PLAY_PAUSE -> coordinator.togglePrimaryPlayback()
            ACTION_STOP_AMBIENT -> coordinator.stopAmbientOnly()
            ACTION_STOP_ALL -> {
                coordinator.stopAll()
                stopSelfCleanly()
                return START_NOT_STICKY
            }
        }

        val current = coordinator.summary.value
        if (current.isAnyAudioActive || !isInForeground) {
            updateForegroundNotification(current)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        observerJob?.cancel()
        scope.cancel()
        releaseWakeLock()
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun observeAudioSummary() {
        observerJob?.cancel()
        observerJob = scope.launch {
            coordinator.summary.collect { summary ->
                if (summary.isAnyAudioActive) {
                    acquireWakeLockIfNeeded()
                    updateForegroundNotification(summary)
                } else if (isInForeground) {
                    releaseWakeLock()
                    stopSelfCleanly()
                }
            }
        }
    }

    private fun initMediaSession() {
        val session = MediaSession(this, "FolioAudioSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    coordinator.togglePrimaryPlayback()
                }

                override fun onPause() {
                    coordinator.togglePrimaryPlayback()
                }

                override fun onStop() {
                    coordinator.stopAll()
                }
            })
            isActive = true
        }
        mediaSession = session
    }

    private fun updateForegroundNotification(summary: BackgroundAudioSummary) {
        updateMediaSessionState(summary)
        val notification = buildNotification(summary)
        if (!isInForeground) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isInForeground = true
        } else {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun updateMediaSessionState(summary: BackgroundAudioSummary) {
        val session = mediaSession ?: return
        val title = when {
            summary.isTtsPlaying && summary.documentTitle.isNotBlank() -> summary.documentTitle
            summary.activeAmbientTitle.isNotBlank() -> summary.activeAmbientTitle
            else -> getString(R.string.app_name)
        }
        val subtitle = buildList {
            if (summary.isTtsPlaying) add(summary.voiceLabel)
            if (summary.isAmbientPlaying || summary.isAmbientLoading) {
                add(summary.activeAmbientTitle.ifBlank { "Ambient Sound" })
            }
        }.joinToString(" • ").ifBlank { getString(R.string.background_playback_active) }

        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
                .build()
        )

        val pbState = if (summary.isAnyAudioActive) {
            PlaybackState.STATE_PLAYING
        } else {
            PlaybackState.STATE_PAUSED
        }
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_STOP
                )
                .setState(pbState, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1.0f)
                .build()
        )
    }

    private fun buildNotification(summary: BackgroundAudioSummary): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, FolioAudioService::class.java).setAction(ACTION_TOGGLE_PLAY_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopAllIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, FolioAudioService::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when {
            summary.isTtsPlaying && summary.documentTitle.isNotBlank() -> summary.documentTitle
            summary.activeAmbientTitle.isNotBlank() -> summary.activeAmbientTitle
            else -> getString(R.string.app_name)
        }
        val text = buildList {
            if (summary.isTtsPlaying) add("Reading: ${summary.voiceLabel}")
            if (summary.isAmbientPlaying) add("Ambient: ${summary.activeAmbientTitle}")
            else if (summary.isAmbientLoading) add("Loading ${summary.activeAmbientTitle}…")
        }.joinToString(" • ").ifBlank { getString(R.string.background_playback_active) }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val toggleIcon = if (summary.isAnyAudioActive) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val toggleLabel = if (summary.isAnyAudioActive) "Pause" else "Resume"

        builder
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentPending)
            .setOngoing(summary.isAnyAudioActive)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(toggleIcon, toggleLabel, toggleIntent).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "Stop",
                    stopAllIntent
                ).build()
            )

        mediaSession?.sessionToken?.let { token ->
            builder.style = Notification.MediaStyle()
                .setMediaSession(token)
                .setShowActionsInCompactView(0, 1)
        }

        return builder.build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Background Audio & Narration",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Controls for background PDF narration and ambient reading sounds"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLockIfNeeded() {
        val current = wakeLock
        if (current != null && current.isHeld) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "folio:media_playback").apply {
            setReferenceCounted(false)
            // Bounded wake lock safety timeout (4 hours max continuous session)
            acquire(4 * 60 * 60 * 1000L)
        }
        wakeLock = wl
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun stopSelfCleanly() {
        isInForeground = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    companion object {
        private const val CHANNEL_ID = "folio_playback_channel"
        private const val NOTIFICATION_ID = 4102

        const val ACTION_SYNC = "com.example.action.SYNC_PLAYBACK"
        const val ACTION_TOGGLE_PLAY_PAUSE = "com.example.action.TOGGLE_PLAY_PAUSE"
        const val ACTION_STOP_AMBIENT = "com.example.action.STOP_AMBIENT"
        const val ACTION_STOP_ALL = "com.example.action.STOP_ALL"
    }
}
