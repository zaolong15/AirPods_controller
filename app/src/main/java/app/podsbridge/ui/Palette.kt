package app.podsbridge.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.delay

/** 没有媒体或取色失败时的基准色：取自参考图那套蓝。 */
val DefaultSeed = Color(0xFF2B6EA6)

/**
 * 由封面主色派生的整套配色。
 *
 * 参考图里的蓝并不是写死的，而是「封面偏蓝」时推出来的结果：顶部压到很暗、
 * 底部抬到偏亮，文字走白与浅色，玻璃按钮带同色相的半透明渐变。
 * 换一张红封面的专辑，整套就会变成深红到亮红。
 */
data class PodsPalette(
    val top: Color,
    val mid: Color,
    val bottom: Color,
    val glassTop: Color,
    val glassBottom: Color,
    val border: Color,
    val buttonTop: Color,
    val buttonBottom: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color
)

val LocalPalette = staticCompositionLocalOf { paletteFrom(DefaultSeed) }

fun paletteFrom(seed: Color): PodsPalette {
    val hsl = toHsl(seed)
    val h = hsl[0]
    val s = hsl[1].coerceIn(0.25f, 0.85f)
    return PodsPalette(
        top = hslColor(h, (s * 0.9f).coerceIn(0.35f, 0.75f), 0.12f),
        mid = hslColor(h, (s * 0.85f).coerceIn(0.35f, 0.70f), 0.24f),
        bottom = hslColor(h, (s * 0.55f).coerceIn(0.25f, 0.55f), 0.42f),
        glassTop = Color.White.copy(alpha = 0.16f),
        glassBottom = Color.White.copy(alpha = 0.05f),
        border = Color.White.copy(alpha = 0.22f),
        buttonTop = hslColor(h, 0.60f, 0.68f).copy(alpha = 0.55f),
        buttonBottom = hslColor(h, 0.55f, 0.42f).copy(alpha = 0.55f),
        textPrimary = Color(0xFFF6FAFE),
        textSecondary = hslColor(h, 0.65f, 0.77f),
        accent = hslColor(h, 0.80f, 0.76f),
        onAccent = hslColor(h, 0.70f, 0.10f)
    )
}

/**
 * 切歌时让主题色平滑过渡。
 *
 * 这里没有用 animateColorAsState——它在 animation 模块里，而本项目只保证
 * animation-core 可用；用定时插值实现同样效果，不引入额外依赖。
 */
@Composable
fun rememberAnimatedSeed(target: Color): Color {
    var shown by remember { mutableStateOf(target) }
    LaunchedEffect(target) {
        val from = shown
        if (from == target) return@LaunchedEffect
        val start = System.currentTimeMillis()
        while (true) {
            val t = ((System.currentTimeMillis() - start) / 650f).coerceIn(0f, 1f)
            shown = lerp(from, target, t)
            if (t >= 1f) break
            delay(16)
        }
    }
    return shown
}

internal fun toHsl(c: Color): FloatArray {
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

internal fun hslColor(h: Float, s: Float, l: Float): Color {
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
