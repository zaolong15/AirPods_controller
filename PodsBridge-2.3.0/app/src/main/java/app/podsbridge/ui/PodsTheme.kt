package app.podsbridge.ui

import androidx.compose.animation.core.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.podsbridge.media.MediaStore

/** 没有媒体时的品牌色，也是回退目标。 */
val DefaultSeed = Color(0xFFB4532A)

val WarmLight = lightColorScheme(
    primary = Color(0xFFB4532A), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCD), onPrimaryContainer = Color(0xFF3B1100),
    secondaryContainer = Color(0xFFF3DED5),
    background = Color(0xFFFDF2EC), onBackground = Color(0xFF3B2A22),
    surface = Color(0xFFFFF8F4), onSurface = Color(0xFF3B2A22),
    surfaceVariant = Color(0xFFF3DED5), onSurfaceVariant = Color(0xFF52443D),
)

val WarmDark = darkColorScheme(
    primary = Color(0xFFFFB59A), onPrimary = Color(0xFF5B1B00),
    primaryContainer = Color(0xFF813A15), onPrimaryContainer = Color(0xFFFFDBCD),
    background = Color(0xFF1F1612), onBackground = Color(0xFFF0DFD7),
    surface = Color(0xFF281D18), onSurface = Color(0xFFF0DFD7),
    surfaceVariant = Color(0xFF52443D), onSurfaceVariant = Color(0xFFD7C2B9),
)

/**
 * 由封面主色推导配色。
 *
 * 只改 primary / container / background / surface 这几项，其余保持原方案，
 * 避免整套色板被封面带偏。饱和度和亮度都做了钳制：封面再灰再暗，也不会推出
 * 一个对比度崩掉的按钮色。
 */
fun schemeFrom(seed: Color, dark: Boolean): ColorScheme {
    val base = if (dark) WarmDark else WarmLight
    val hsl = toHsl(seed)
    val h = hsl[0]
    val s = hsl[1].coerceIn(0.28f, 0.68f)

    val primary = if (dark) hslColor(h, s, 0.74f) else hslColor(h, s, 0.42f)
    val onPrimary = if (dark) hslColor(h, s * 0.8f, 0.14f) else Color.White
    val container = if (dark) hslColor(h, s * 0.9f, 0.28f) else hslColor(h, s * 0.5f, 0.90f)
    val onContainer = if (dark) hslColor(h, s * 0.5f, 0.94f) else hslColor(h, s * 0.75f, 0.20f)

    return base.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        background = lerp(base.background, primary, if (dark) 0.06f else 0.035f),
        surface = lerp(base.surface, primary, if (dark) 0.07f else 0.04f),
        surfaceVariant = lerp(base.surfaceVariant, primary, if (dark) 0.12f else 0.07f),
        onSurfaceVariant = lerp(base.onSurfaceVariant, primary, if (dark) 0.10f else 0.06f),
    )
}

private fun blend(a: ColorScheme, b: ColorScheme, t: Float): ColorScheme {
    if (t <= 0.001f) return a
    return a.copy(
        primary = lerp(a.primary, b.primary, t),
        onPrimary = lerp(a.onPrimary, b.onPrimary, t),
        primaryContainer = lerp(a.primaryContainer, b.primaryContainer, t),
        onPrimaryContainer = lerp(a.onPrimaryContainer, b.onPrimaryContainer, t),
        background = lerp(a.background, b.background, t),
        surface = lerp(a.surface, b.surface, t),
        surfaceVariant = lerp(a.surfaceVariant, b.surfaceVariant, t),
        onSurfaceVariant = lerp(a.onSurfaceVariant, b.onSurfaceVariant, t),
    )
}

/**
 * 封面主色驱动的主题。没有媒体时 blend 收到 0，配色精确回到默认方案，
 * 而不是"接近默认"——回退必须是可预期的。
 */
@Composable
fun PodsTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val base = if (dark) WarmDark else WarmLight
    val seed = MediaStore.state.collectAsState().value.seed
    val target = seed ?: DefaultSeed

    val animatedSeed by animateColorAsState(target, tween(650), label = "seed")
    val blendAmount by animateFloatAsState(if (seed != null) 1f else 0f, tween(650), label = "blend")

    val derived = remember(animatedSeed, dark) { schemeFrom(animatedSeed, dark) }
    MaterialTheme(colorScheme = blend(base, derived, blendAmount), content = content)
}

private fun toHsl(c: Color): FloatArray {
    val r = c.red
    val g = c.green
    val b = c.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val l = (max + min) / 2f
    if (max == min) return floatArrayOf(0f, 0f, l)
    val d = max - min
    val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
    val h = when (max) {
        r -> (g - b) / d + if (g < b) 6f else 0f
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    } / 6f
    return floatArrayOf(h, s, l)
}

private fun hslColor(h: Float, s: Float, l: Float): Color {
    if (s <= 0f) return Color(l, l, l)
    val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
    val p = 2f * l - q
    fun channel(t0: Float): Float {
        var t = t0
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 1f / 2f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }
    return Color(channel(h + 1f / 3f), channel(h), channel(h - 1f / 3f))
}
