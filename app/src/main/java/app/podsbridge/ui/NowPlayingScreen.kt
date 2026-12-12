package app.podsbridge.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.podsbridge.media.MediaListener
import app.podsbridge.media.MediaStore
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 「正在播放」独立页面。
 *
 * 版式严格对齐参考图：顶栏左关闭 / 中时间 / 右耳机图标，中部圆角封面，
 * 下方标题与艺人，底部上一首、带进度环的播放暂停、下一首。
 * 配色固定为蓝调玻璃，不随封面主色变化——这是该页的硬性视觉约束。
 */
@Composable
fun NowPlayingScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val np by MediaStore.state.collectAsState()
    val listenerReady by MediaStore.listenerConnected.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(np.playing, np.positionMs) {
        while (np.playing) {
            now = System.currentTimeMillis()
            delay(500)
        }
        now = System.currentTimeMillis()
    }

    val clock = remember(now / 30000L) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    }
    val progress = if (np.durationMs > 0) {
        (np.positionAt(now).toFloat() / np.durationMs).coerceIn(0f, 1f)
    } else 0f

    val openListenerSettings: (() -> Unit)? = if (!listenerReady) {
        {
            ctx.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    } else null

    PodsBackground {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 28.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassCircleButton(44.dp, onClose) { CloseIcon(18.dp) }
                Text(clock, color = p.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Medium)
                GlassCircleButton(44.dp, {}) { AirPodsIcon(22.dp) }
            }

            Spacer(Modifier.weight(1f))

            Artwork(
                art = np.art,
                size = 168.dp,
                onClick = if (!listenerReady) {
                    {
                        ctx.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                } else null
            )

            Spacer(Modifier.height(22.dp))

            Text(
                np.title.ifEmpty { "未在播放" },
                color = p.textPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Text(
                np.artist.ifEmpty {
                    if (listenerReady) "当前没有媒体" else "点封面去授予通知使用权"
                },
                color = p.textSecondary,
                fontSize = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.weight(1f))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassCircleButton(60.dp, { MediaListener.prev() }, enabled = np.hasMedia) {
                    PrevIcon(22.dp)
                }
                Box(contentAlignment = Alignment.Center) {
                    ProgressRing(progress, 84.dp, 3.dp)
                    GlassCircleButton(66.dp, { MediaListener.toggle() }, enabled = np.hasMedia) {
                        if (np.playing) PauseIcon(24.dp) else PlayIcon(24.dp)
                    }
                }
                GlassCircleButton(60.dp, { MediaListener.next() }, enabled = np.hasMedia) {
                    NextIcon(22.dp)
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun Artwork(art: ImageBitmap?, size: Dp, onClick: (() -> Unit)?) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.05f))
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.20f), shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (art != null) {
            Image(
                bitmap = art,
                contentDescription = "专辑封面",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
