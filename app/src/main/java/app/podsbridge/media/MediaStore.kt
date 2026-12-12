package app.podsbridge.media

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * 当前正在播放的媒体。
 *
 * positionMs 是「最后一次从系统读到的位置」，updatedAt 是读到它的时刻；
 * 界面用 `positionMs + (now - updatedAt) * speed` 插值，避免每秒去问一次系统。
 * seed 为空表示没有封面或取色失败，主题据此回退。
 */
data class NowPlaying(
    val title: String = "",
    val artist: String = "",
    val art: ImageBitmap? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val updatedAt: Long = 0L,
    val speed: Float = 1f,
    val durationMs: Long = 0L,
    val seed: Color? = null,
    val source: String = "",
) {
    val hasMedia: Boolean get() = title.isNotEmpty() || art != null

    /** 播放中时按经过时间插值，暂停时停在原位。 */
    fun positionAt(now: Long): Long {
        val raw = if (playing) positionMs + ((now - updatedAt).coerceAtLeast(0) * speed).toLong() else positionMs
        return raw.coerceIn(0L, if (durationMs > 0) durationMs else Long.MAX_VALUE)
    }
}

object MediaStore {
    val state = MutableStateFlow(NowPlaying())

    /** 通知使用权是否已连上。权限被系统回收时这里会变 false，界面据此回退提示。 */
    val listenerConnected = MutableStateFlow(false)

    fun update(f: (NowPlaying) -> NowPlaying) = state.update(f)

    fun clear() {
        state.value = NowPlaying()
    }
}
