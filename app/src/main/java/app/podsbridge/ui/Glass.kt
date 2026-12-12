package app.podsbridge.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* ---------- 容器 ---------- */

/** 全局背景：顶部压暗、底部抬亮，色相跟随当前封面。 */
@Composable
fun PodsBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0f to p.top, 0.55f to p.mid, 1f to p.bottom)),
        content = content
    )
}

/** 带标题的玻璃卡片。 */
@Composable
fun GlassSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(p.glassTop, p.glassBottom)))
            .border(1.dp, p.border, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = p.accent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        content()
    }
}

/** 无标题玻璃卡片。 */
@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(p.glassTop, p.glassBottom)))
            .border(1.dp, p.border, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

/* ---------- 按钮 ---------- */

/** 圆形玻璃按钮：播放器顶栏与底栏的圆钮都用它。 */
@Composable
fun GlassCircleButton(
    size: Dp,
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val p = LocalPalette.current
    val a = if (enabled) 1f else 0.35f
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    listOf(p.buttonTop.copy(alpha = p.buttonTop.alpha * a), p.buttonBottom.copy(alpha = p.buttonBottom.alpha * a))
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.36f * a), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/** 胶囊玻璃按钮，用于原来 Material 的 Button / OutlinedButton 位置。 */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true
) {
    val p = LocalPalette.current
    val a = if (enabled) 1f else 0.35f
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .clip(shape)
            .background(
                if (primary) {
                    Brush.verticalGradient(
                        listOf(p.accent.copy(alpha = 0.88f * a), p.buttonBottom.copy(alpha = 0.88f * a))
                    )
                } else {
                    Brush.verticalGradient(listOf(p.glassTop, p.glassBottom))
                }
            )
            .border(1.dp, if (primary) Color.White.copy(alpha = 0.5f * a) else p.border, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (primary) p.onAccent else p.textPrimary.copy(alpha = a),
            fontSize = 13.sp,
            fontWeight = if (primary) FontWeight.Medium else FontWeight.Normal
        )
    }
}

/** 玻璃选项片，替换 FilterChip。 */
@Composable
fun GlassChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    val p = LocalPalette.current
    val a = if (enabled) 1f else 0.35f
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .clip(shape)
            .background(
                if (selected) {
                    Brush.verticalGradient(
                        listOf(p.accent.copy(alpha = 0.85f * a), p.buttonBottom.copy(alpha = 0.85f * a))
                    )
                } else {
                    Brush.verticalGradient(listOf(p.glassTop, p.glassBottom))
                }
            )
            .border(1.dp, if (selected) Color.White.copy(alpha = 0.5f) else p.border, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text,
            color = if (selected) p.onAccent else p.textSecondary.copy(alpha = a),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
        )
    }
}

/** 底部导航：整条玻璃条，选中项用强调色高亮。 */
@Composable
fun GlassTabBar(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(26.dp)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(p.glassTop, p.glassBottom)))
            .border(1.dp, p.border, shape)
            .padding(6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (on) {
                            Brush.verticalGradient(
                                listOf(p.accent.copy(alpha = 0.78f), p.buttonBottom.copy(alpha = 0.78f))
                            )
                        } else {
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                        }
                    )
                    .clickable { onSelect(i) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    color = if (on) p.onAccent else p.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal
                )
            }
        }
    }
}

/* ---------- 图标：全部用 Canvas 画，不引入图标库 ---------- */

@Composable
fun CloseIcon(size: Dp = 18.dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val s = w * 0.18f
        drawLine(color, Offset(s, s), Offset(w - s, h - s), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
        drawLine(color, Offset(w - s, s), Offset(s, h - s), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
    }
}

@Composable
fun PrevIcon(size: Dp = 22.dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.48f, h * 0.18f); lineTo(w * 0.48f, h * 0.82f); lineTo(w * 0.06f, h * 0.5f); close()
            moveTo(w * 0.94f, h * 0.18f); lineTo(w * 0.94f, h * 0.82f); lineTo(w * 0.52f, h * 0.5f); close()
        }
        drawPath(path, color)
    }
}

@Composable
fun NextIcon(size: Dp = 22.dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.06f, h * 0.18f); lineTo(w * 0.06f, h * 0.82f); lineTo(w * 0.48f, h * 0.5f); close()
            moveTo(w * 0.52f, h * 0.18f); lineTo(w * 0.52f, h * 0.82f); lineTo(w * 0.94f, h * 0.5f); close()
        }
        drawPath(path, color)
    }
}

@Composable
fun PauseIcon(size: Dp = 24.dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val r = CornerRadius(w * 0.05f, w * 0.05f)
        drawRoundRect(color, Offset(w * 0.24f, h * 0.18f), Size(w * 0.18f, h * 0.64f), r)
        drawRoundRect(color, Offset(w * 0.58f, h * 0.18f), Size(w * 0.18f, h * 0.64f), r)
    }
}

@Composable
fun PlayIcon(size: Dp = 24.dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.28f, h * 0.16f); lineTo(w * 0.28f, h * 0.84f); lineTo(w * 0.84f, h * 0.5f); close()
        }
        drawPath(path, color)
    }
}

/** 简化版双耳塞图标，对应参考图右上角那个圆钮。 */
@Composable
fun AirPodsIcon(size: Dp = 22.dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val r = CornerRadius(w * 0.05f, w * 0.05f)
        fun bud(cx: Float) {
            drawCircle(color, radius = w * 0.13f, center = Offset(cx, h * 0.36f))
            drawRoundRect(color, Offset(cx - w * 0.05f, h * 0.44f), Size(w * 0.10f, h * 0.36f), r)
        }
        bud(w * 0.30f)
        bud(w * 0.70f)
    }
}

/** 环绕播放键的进度环：暗环铺底，亮弧按进度走。 */
@Composable
fun ProgressRing(progress: Float, size: Dp, stroke: Dp = 3.dp) {
    Canvas(Modifier.size(size)) {
        val sw = stroke.toPx()
        val inset = sw / 2f
        val arcSize = Size(this.size.width - sw, this.size.height - sw)
        drawArc(
            color = Color.White.copy(alpha = 0.28f),
            startAngle = 0f, sweepAngle = 360f, useCenter = false,
            topLeft = Offset(inset, inset), size = arcSize,
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
        drawArc(
            color = Color.White,
            startAngle = -90f, sweepAngle = 360f * progress.coerceIn(0f, 1f), useCenter = false,
            topLeft = Offset(inset, inset), size = arcSize,
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
    }
}
