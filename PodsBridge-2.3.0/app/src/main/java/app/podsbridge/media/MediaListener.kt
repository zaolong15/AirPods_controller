package app.podsbridge.media

import android.content.ComponentName
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.palette.graphics.Palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 读取系统媒体会话。
 *
 * Android 没有「查询正在播放」的公开 API，唯一通道是通知使用权（NotificationListenerService），
 * 拿到 MediaSessionManager 的活跃会话后才能读元数据、发控制命令。
 * 封面在后台线程降采样并取主色，避免大图直接进内存。
 */
class MediaListener : NotificationListenerService() {

    companion object {
        @Volatile private var controller: MediaController? = null

        fun toggle() {
            val c = controller ?: return
            val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
            runCatching { if (playing) c.transportControls.pause() else c.transportControls.play() }
        }

        fun next() {
            runCatching { controller?.transportControls?.skipToNext() }
        }

        fun prev() {
            runCatching { controller?.transportControls?.skipToPrevious() }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var msm: MediaSessionManager? = null
    private var token: ComponentName? = null

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> bind(list) }

    private val cb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = pushMeta()
        override fun onPlaybackStateChanged(state: PlaybackState?) = pushState()
        override fun onSessionDestroyed() = MediaStore.clear()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        MediaStore.listenerConnected.value = true
        val m = getSystemService(MediaSessionManager::class.java) ?: return
        msm = m
        val t = ComponentName(this, MediaListener::class.java)
        token = t
        runCatching { m.addOnActiveSessionsChangedListener(sessionsChanged, t) }
        bind(runCatching { m.getActiveSessions(t) }.getOrNull())
    }

    override fun onListenerDisconnected() {
        MediaStore.listenerConnected.value = false
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsChanged) }
        detach()
        MediaStore.clear()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        MediaStore.listenerConnected.value = false
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsChanged) }
        detach()
        MediaStore.clear()
        super.onDestroy()
    }

    /** 优先接管正在播放的那一条，否则取第一条。 */
    private fun bind(list: List<MediaController>?) {
        val next = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list?.firstOrNull()
        if (next == null) {
            detach()
            MediaStore.clear()
            return
        }
        if (next.sessionToken == controller?.sessionToken) {
            pushState()
            return
        }
        detach()
        controller = next
        runCatching { next.registerCallback(cb) }
        pushMeta()
        pushState()
    }

    private fun detach() {
        val old = controller ?: return
        runCatching { old.unregisterCallback(cb) }
        controller = null
    }

    @Suppress("DEPRECATION")
    private fun pushMeta() {
        val c = controller ?: return
        val md = c.metadata ?: return
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)

        MediaStore.update {
            it.copy(title = title, artist = artist, durationMs = duration, source = c.packageName)
        }
        if (art == null) {
            MediaStore.update { it.copy(art = null, seed = null) }
            return
        }
        val tokenAtRequest = c.sessionToken
        scope.launch {
            val small = downscale(art)
            val rgb = runCatching {
                val p = Palette.from(small).clearFilters().generate()
                (p.vibrantSwatch ?: p.dominantSwatch ?: p.mutedSwatch)?.rgb
            }.getOrNull()
            // 切歌很快时，慢的取色结果不能覆盖新会话的封面。
            if (controller?.sessionToken != tokenAtRequest) return@launch
            MediaStore.update {
                it.copy(art = small.asImageBitmap(), seed = rgb?.let { v -> Color(v) })
            }
        }
    }

    private fun pushState() {
        val ps = controller?.playbackState ?: return
        MediaStore.update {
            it.copy(
                playing = ps.state == PlaybackState.STATE_PLAYING,
                positionMs = ps.position.coerceAtLeast(0L),
                updatedAt = System.currentTimeMillis(),
                speed = ps.playbackSpeed.takeIf { s -> s > 0f } ?: 1f
            )
        }
    }

    /** 封面只留 320px：足够 64dp 显示，内存占用降到千分之一量级。 */
    private fun downscale(src: Bitmap, max: Int = 320): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= max && h <= max) return src
        val k = max.toFloat() / maxOf(w, h)
        return runCatching {
            Bitmap.createScaledBitmap(src, (w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1), true)
        }.getOrDefault(src)
    }
}
