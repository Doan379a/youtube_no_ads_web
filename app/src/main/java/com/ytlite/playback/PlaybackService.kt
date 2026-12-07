package com.ytlite.playback

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.ytlite.data.Prefs
import com.ytlite.ui.MainActivity
import com.ytlite.web.WebViewHolder

/**
 * Foreground service phát media: Media3 tự dựng thông báo MediaStyle,
 * điều khiển màn hình khoá, tai nghe Bluetooth… dựa trên WebPlayer.
 * Service còn giữ WakeLock/WifiLock và pause khi rút tai nghe.
 * Audio focus do Chromium (AudioFocusDelegate) tự quản lý — KHÔNG xin thêm ở đây,
 * nếu không hai bên sẽ giành focus và video bị pause ngay khi có tiếng.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val webPlayer get() = WebViewHolder.player

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private var noisyRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                WebViewHolder.commands.pause()
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) onStartPlaying() else onStopPlaying()
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Next/Prev chuyển thẳng sang YouTube (playlist có 1 item nên phải tự override).
        val forwarding = object : ForwardingPlayer(webPlayer) {
            override fun seekToNext() = WebViewHolder.commands.next()
            override fun seekToNextMediaItem() = WebViewHolder.commands.next()
            override fun seekToPreviousMediaItem() = WebViewHolder.commands.previous()
            override fun seekToPrevious() {
                if (currentPosition > 3_000) seekTo(0) else WebViewHolder.commands.previous()
            }
        }

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, forwarding)
            .setSessionActivity(openApp)
            .build()
        webPlayer.addListener(playerListener)
        if (webPlayer.isPlaying) onStartPlaying()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Vuốt app khỏi đa nhiệm: còn phát nền thì giữ lại, không thì dừng hẳn.
        if (!Prefs.bgPlay || !webPlayer.playWhenReady) {
            WebViewHolder.commands.pause()
            stopSelf()
        }
    }

    override fun onDestroy() {
        webPlayer.removeListener(playerListener)
        onStopPlaying()
        session?.release()
        session = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- locks

    private fun onStartPlaying() {
        acquireLocks()
        if (!noisyRegistered) {
            ContextCompat.registerReceiver(
                this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyRegistered = true
        }
    }

    private fun onStopPlaying() {
        releaseLocks()
        if (noisyRegistered) {
            runCatching { unregisterReceiver(noisyReceiver) }
            noisyRegistered = false
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireLocks() {
        if (wakeLock == null) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YtLite:playback")
                .apply { setReferenceCounted(false) }
        }
        if (wifiLock == null) {
            val wm = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "YtLite:playback").apply { setReferenceCounted(false) }
        }
        wakeLock?.takeIf { !it.isHeld }?.acquire()
        wifiLock?.takeIf { !it.isHeld }?.acquire()
    }

    private fun releaseLocks() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
    }

}
