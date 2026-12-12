package app.podsbridge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import app.podsbridge.media.MediaStore

/**
 * 应用主题：整套配色由「正在播放」的封面主色驱动。
 *
 * 没有媒体或取色失败时回退到 [DefaultSeed]（参考图那套蓝）。
 * 换歌时种子色在 650ms 内插值过渡，背景、玻璃容器、按钮、文字一起变。
 *
 * 亮色模式下同样使用这套深色调：整个设计依赖深底 + 半透明玻璃，
 * 反成浅色会让容器失去层次。
 */
@Composable
fun PodsTheme(content: @Composable () -> Unit) {
    val seed = MediaStore.state.collectAsState().value.seed ?: DefaultSeed
    val animated = rememberAnimatedSeed(seed)
    val p = remember(animated) { paletteFrom(animated) }
    val scheme = remember(p) {
        darkColorScheme(
            primary = p.accent,
            onPrimary = p.onAccent,
            primaryContainer = p.mid,
            onPrimaryContainer = p.textPrimary,
            secondary = p.textSecondary,
            onSecondary = p.onAccent,
            background = p.top,
            onBackground = p.textPrimary,
            surface = p.mid,
            onSurface = p.textPrimary,
            surfaceVariant = p.mid,
            onSurfaceVariant = p.textSecondary,
            outline = p.textSecondary.copy(alpha = 0.5f),
            error = Color(0xFFFF8A80),
            onError = Color(0xFF2B0A12)
        )
    }
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
