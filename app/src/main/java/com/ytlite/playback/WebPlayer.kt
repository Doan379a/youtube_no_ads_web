package com.ytlite.playback

import android.net.Uri
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * "Player" ảo cho Media3: trạng thái lấy từ thẻ <video> trong WebView (qua JsBridge),
 * lệnh điều khiển (từ thông báo, tai nghe, màn hình khoá) được chuyển thành JavaScript.
 */
@UnstableApi
class WebPlayer(private val commands: Commands) : SimpleBasePlayer(Looper.getMainLooper()) {

    interface Commands {
        fun play()
        fun pause()
        fun seek(positionMs: Long)
        fun next()
        fun previous()
    }

    data class Info(
        val id: String = "",
        val playing: Boolean = false,
        val positionMs: Long = 0,
        val durationMs: Long = 0,
        val rate: Float = 1f,
        val title: String = "",
        val artist: String = "",
        val artwork: String = "",
        val isAd: Boolean = false,
        val ended: Boolean = false,
    )

    var info = Info()
        private set

    val hasMedia: Boolean get() = info.id.isNotEmpty()

    fun update(newInfo: Info) {
        info = newInfo
        invalidateState()
    }

    override fun getState(): State {
        val available = Player.Commands.Builder()
            .addAll(
                COMMAND_PLAY_PAUSE,
                COMMAND_STOP,
                COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                COMMAND_SEEK_TO_NEXT,
                COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                COMMAND_SEEK_TO_PREVIOUS,
                COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                COMMAND_SEEK_BACK,
                COMMAND_SEEK_FORWARD,
                COMMAND_GET_CURRENT_MEDIA_ITEM,
                COMMAND_GET_TIMELINE,
                COMMAND_GET_METADATA,
                COMMAND_RELEASE,
            )
            .build()

        val builder = State.Builder()
            .setAvailableCommands(available)
            .setPlayWhenReady(info.playing, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)

        if (!hasMedia) return builder.setPlaybackState(STATE_IDLE).build()

        val title = if (info.isAd) "Đang bỏ qua quảng cáo…" else info.title
        val artworkUri = info.artwork.takeIf { it.startsWith("http") }
            ?: "https://i.ytimg.com/vi/${info.id}/hqdefault.jpg"
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setDisplayTitle(title)
            .setArtist(info.artist)
            .setArtworkUri(Uri.parse(artworkUri))
            .build()
        val item = MediaItem.Builder()
            .setMediaId(info.id)
            .setMediaMetadata(metadata)
            .build()
        val itemData = MediaItemData.Builder(info.id)
            .setMediaItem(item)
            .setMediaMetadata(metadata)
            .setDurationUs(if (info.durationMs > 0) info.durationMs * 1000 else C.TIME_UNSET)
            .setIsSeekable(info.durationMs > 0)
            .setIsDynamic(false)
            .build()

        return builder
            .setPlaylist(listOf(itemData))
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs(info.positionMs)
            .setPlaybackParameters(PlaybackParameters(info.rate))
            .setPlaybackState(if (info.ended) STATE_ENDED else STATE_READY)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        info = info.copy(playing = playWhenReady)
        if (playWhenReady) commands.play() else commands.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        info = info.copy(playing = false)
        commands.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> commands.next()
            COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> commands.previous()
            else -> if (positionMs != C.TIME_UNSET) {
                val pos = positionMs.coerceAtLeast(0)
                info = info.copy(positionMs = pos, ended = false)
                commands.seek(pos)
            }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()
}
