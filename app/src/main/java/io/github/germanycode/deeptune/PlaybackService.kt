package io.github.germanycode.deeptune

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat

// The system side of the player. While music plays (and for a while after a pause) it keeps a
// media notification and an active MediaSession, which is what Android and HyperOS use for the
// media card in the notification shade, the lock screen controls and the island around the camera.
// The page stays the source of truth: buttons here send a command to the page, the page plays or
// pauses and reports back through setPlaying().
class PlaybackService : Service() {

    companion object {
        const val ACTION_CMD = "io.github.germanycode.deeptune.CMD"
        const val EXTRA_CMD = "cmd"
        const val CMD_PLAY = "play"
        const val CMD_PAUSE = "pause"
        const val CMD_NEXT = "next"
        const val CMD_STOP = "stop"
        private const val EXTRA_TITLE = "title"
        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 1
        private const val PAUSED_TIMEOUT_MS = 60 * 60 * 1000L
        private const val RESUME_WINDOW_MS = 30 * 60 * 1000L

        @Volatile var instance: PlaybackService? = null
        private var art: Bitmap? = null

        // Called by the page (through MainActivity) whenever it starts, pauses or changes track.
        fun update(ctx: Context, playing: Boolean, title: String) {
            val s = instance
            if (s != null) { s.apply(playing, title); return }
            if (!playing) return
            val i = Intent(ctx, PlaybackService::class.java).putExtra(EXTRA_TITLE, title)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun setArt(png: ByteArray) {
            art = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return
            instance?.refresh()
        }

        fun setArtBase64(b64: String) = try { setArt(Base64.decode(b64, Base64.DEFAULT)) } catch (_: Exception) {}
    }

    private lateinit var session: MediaSessionCompat
    private lateinit var audio: AudioManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var playing = false
    private var title = "Deep Tune"
    private var foreground = false
    private var hasFocus = false
    private var resumeOnGain = false
    private val handler = Handler(Looper.getMainLooper())
    private val pausedTimeout = Runnable { send(CMD_STOP) }

    // Headphones: like Spotify, pause the moment the sound would move to the loudspeaker
    // (AirPods taken out or disconnected, a cable pulled), and remember why we paused, so that
    // when the headphones come back within half an hour the music starts again by itself.
    // Ear-detection play/pause from AirPods arrives as media buttons on the MediaSession below.
    private var pausedByOutputAt = 0L
    private var noisyRegistered = false
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && playing) {
                pausedByOutputAt = System.currentTimeMillis()
                send(CMD_PAUSE)
            }
        }
    }
    private val resumeOnHeadphones = Runnable { if (!playing) send(CMD_PLAY) }
    private val deviceCallback by lazy {
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                if (playing || pausedByOutputAt == 0L) return
                if (added.none { it.isSink && isHeadphones(it.type) }) return
                val fresh = System.currentTimeMillis() - pausedByOutputAt < RESUME_WINDOW_MS
                pausedByOutputAt = 0L
                // Give Bluetooth a moment to take the audio route before the music starts.
                if (fresh) handler.postDelayed(resumeOnHeadphones, 1200)
            }
        }
    }

    private fun isHeadphones(type: Int) = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
        26 /* TYPE_BLE_HEADSET */, 27 /* TYPE_BLE_SPEAKER */ -> true
        else -> false
    }

    private fun listenNoisy(on: Boolean) {
        if (on == noisyRegistered) return
        if (on) {
            val f = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisyReceiver, f, Context.RECEIVER_EXPORTED)
            else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(noisyReceiver, f)
        } else {
            try { unregisterReceiver(noisyReceiver) } catch (_: Exception) {}
        }
        noisyRegistered = on
    }

    private val focusRequest by lazy {
        AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributesCompat.Builder()
                    .setUsage(AudioAttributesCompat.USAGE_MEDIA)
                    .setContentType(AudioAttributesCompat.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    // Another player started: stop, like any music app.
                    AudioManager.AUDIOFOCUS_LOSS -> { resumeOnGain = false; if (playing) send(CMD_PAUSE) }
                    // A call or a short sound: pause and come back afterwards.
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (playing) { resumeOnGain = true; send(CMD_PAUSE) }
                    AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnGain) { resumeOnGain = false; send(CMD_PLAY) }
                }
            }
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Trình phát nhạc", NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
        session = MediaSessionCompat(this, "DeepTune").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = send(CMD_PLAY)
                override fun onPause() = send(CMD_PAUSE)
                override fun onSkipToNext() = send(CMD_NEXT)
                override fun onStop() = send(CMD_STOP)
            })
            setSessionActivity(openIntent())
            isActive = true
        }
        if (Build.VERSION.SDK_INT >= 23) audio.registerAudioDeviceCallback(deviceCallback, handler)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        apply(true, intent?.getStringExtra(EXTRA_TITLE) ?: title)
        return START_NOT_STICKY
    }

    fun apply(nowPlaying: Boolean, newTitle: String) {
        if (newTitle.isNotBlank()) title = newTitle
        playing = nowPlaying
        handler.removeCallbacks(pausedTimeout)
        if (playing) {
            resumeOnGain = false
            pausedByOutputAt = 0L
            handler.removeCallbacks(resumeOnHeadphones)
            listenNoisy(true)
            if (!hasFocus) hasFocus = AudioManagerCompat.requestAudioFocus(audio, focusRequest) ==
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            holdWake(true)
        } else {
            // Keep focus while waiting to resume after a call; otherwise let other apps play.
            if (!resumeOnGain && hasFocus) { AudioManagerCompat.abandonAudioFocusRequest(audio, focusRequest); hasFocus = false }
            listenNoisy(false)
            holdWake(false)
            handler.postDelayed(pausedTimeout, PAUSED_TIMEOUT_MS)
        }
        refresh()
    }

    fun refresh() {
        val parts = title.split(" · ")
        val name = parts.first()
        val sub = if (parts.size > 1) parts.drop(1).joinToString(" · ") else "Deep Tune"
        val cover = art ?: defaultArt()

        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, name)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, name)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, sub)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, sub)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "Deep Tune")
                .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, cover)
                .putBitmap(MediaMetadataCompat.METADATA_KEY_ART, cover)
                .putBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON, cover)
                .build()
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, if (playing) 1f else 0f
                )
                .build()
        )
        session.isActive = true

        val toggle = if (playing)
            NotificationCompat.Action(R.drawable.ic_pause, "Tạm dừng", cmdIntent(CMD_PAUSE, 1))
        else
            NotificationCompat.Action(R.drawable.ic_play, "Phát", cmdIntent(CMD_PLAY, 2))

        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setLargeIcon(cover)
            .setContentTitle(name)
            .setContentText(sub)
            .setSubText(if (playing) "Đang phát" else "Đã tạm dừng")
            .setContentIntent(openIntent())
            .setDeleteIntent(cmdIntent(CMD_STOP, 5))
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOngoing(playing)
            .setShowWhen(false)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(toggle)
            .addAction(R.drawable.ic_next, "Bài khác", cmdIntent(CMD_NEXT, 3))
            .addAction(R.drawable.ic_close, "Tắt", cmdIntent(CMD_STOP, 4))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1)
                    .setShowCancelButton(true)
                    .setCancelButtonIntent(cmdIntent(CMD_STOP, 4))
            )
            .build()

        if (!foreground) {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foreground = true
        } else {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun defaultArt(): Bitmap =
        ContextCompat.getDrawable(this, R.mipmap.ic_launcher)!!.toBitmap(512, 512)

    private fun openIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun cmdIntent(cmd: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
        this, code,
        Intent(ACTION_CMD).setPackage(packageName).putExtra(EXTRA_CMD, cmd),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun send(cmd: String) {
        sendBroadcast(Intent(ACTION_CMD).setPackage(packageName).putExtra(EXTRA_CMD, cmd))
    }

    private fun holdWake(on: Boolean) {
        if (on) {
            if (wakeLock == null) {
                val pm = getSystemService(POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DeepTune:playback").apply {
                    setReferenceCounted(false)
                }
            }
            wakeLock?.acquire(12 * 60 * 60 * 1000L)
        } else {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
    }

    override fun onDestroy() {
        instance = null
        handler.removeCallbacks(pausedTimeout)
        handler.removeCallbacks(resumeOnHeadphones)
        listenNoisy(false)
        if (Build.VERSION.SDK_INT >= 23) audio.unregisterAudioDeviceCallback(deviceCallback)
        holdWake(false)
        wakeLock = null
        if (hasFocus) AudioManagerCompat.abandonAudioFocusRequest(audio, focusRequest)
        session.isActive = false
        session.release()
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        super.onDestroy()
    }
}
