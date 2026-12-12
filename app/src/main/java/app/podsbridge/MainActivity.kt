package app.podsbridge

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.podsbridge.aap.*
import app.podsbridge.audio.Effects
import app.podsbridge.audio.Ringer
import app.podsbridge.media.MediaListener
import app.podsbridge.media.MediaStore
import app.podsbridge.shizuku.PrivilegedBluetooth
import app.podsbridge.shizuku.ShizukuBridge
import app.podsbridge.ui.PodsTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PodsTheme { App() }
        }
    }
}

private fun hasPerm(ctx: Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

@Composable
private fun App() {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var granted by remember { mutableStateOf(hasPerm(ctx, Manifest.permission.BLUETOOTH_CONNECT)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasPerm(ctx, Manifest.permission.BLUETOOTH_CONNECT)
    }
    LaunchedEffect(Unit) {
        Effects.probe()
        if (!granted) {
            val list = mutableListOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
            if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS)
            launcher.launch(list.toTypedArray())
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar {
                listOf("控制", "音效", "头部", "诊断").forEachIndexed { i, label ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Text(label.take(1)) }, label = { Text(label) })
                }
            }
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!granted) {
                Card { Column(Modifier.padding(16.dp)) {
                    Text("需要「附近的设备」权限才能连接 AirPods")
                    Button(onClick = { launcher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)) }) { Text("授予权限") }
                } }
            }
            when (tab) {
                0 -> ControlTab()
                1 -> EffectsTab()
                2 -> HeadTab()
                else -> DiagTab()
            }
        }
    }
}

@SuppressLint("MissingPermission")
private fun bondedDevices(ctx: Context): List<Pair<String, String>> {
    val ad = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
    return try {
        ad.bondedDevices.map { (it.name ?: "未知设备") to it.address }
            .sortedByDescending { it.first.contains("AirPods", true) }
    } catch (_: SecurityException) { emptyList() }
}

private fun startPods(ctx: Context, action: String, addr: String? = null) {
    if (!hasPerm(ctx, Manifest.permission.BLUETOOTH_CONNECT)) return
    val i = Intent(ctx, PodsService::class.java).setAction(action)
    if (addr != null) i.putExtra(PodsService.EXTRA_ADDR, addr)
    ContextCompat.startForegroundService(ctx, i)
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** 0–100 的耳机端参数滑杆：拖动时只改本地值，松手才下发，避免刷包。 */
@Composable
private fun LabeledSlider(label: String, value: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    var v by remember(value) { mutableStateOf(value.toFloat()) }
    Text("$label：${v.toInt()}", fontSize = 12.sp)
    Slider(
        value = v,
        onValueChange = { v = it },
        valueRange = 0f..100f,
        enabled = enabled,
        onValueChangeFinished = { onChange(v.toInt()) }
    )
}

@Composable
private fun BatteryRow(label: String, b: Battery?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.padding(end = 4.dp))
        LinearProgressIndicator(progress = { (b?.level ?: 0) / 100f }, modifier = Modifier.weight(1f))
        Text(if (b == null) "--" else "${b.level}%" + if (b.charge == Charge.CHARGING) " ⚡" else "")
    }
}

private fun fmtTime(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val total = ms / 1000
    return "%d:%02d".format(total / 60, total % 60)
}

/**
 * 正在播放。进度靠「上次读到的位置 + 经过时间」插值，暂停时不走表；
 * 主题色由 MediaStore 里的封面主色驱动，这里只负责展示。
 */
@Composable
private fun NowPlayingCard() {
    val ctx = LocalContext.current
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

    SectionCard("正在播放") {
        if (!np.hasMedia) {
            Text(
                if (listenerReady) "当前没有媒体在播放。"
                else "未授予「通知使用权」，读不到系统媒体会话。",
                fontSize = 12.sp
            )
            if (!listenerReady) {
                OutlinedButton(onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }) { Text("去授权") }
            }
            return@SectionCard
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val art = np.art
            if (art != null) {
                Image(
                    bitmap = art,
                    contentDescription = "专辑封面",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))
                )
            } else {
                Box(
                    Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(np.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(
                    np.artist.ifEmpty { np.source },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val pos = np.positionAt(now)
        LinearProgressIndicator(
            progress = { if (np.durationMs > 0) (pos.toFloat() / np.durationMs).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth()
        )
        Text("${fmtTime(pos)} / ${fmtTime(np.durationMs)}", fontSize = 11.sp)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { MediaListener.prev() }, modifier = Modifier.weight(1f)) { Text("上一首") }
            Button(onClick = { MediaListener.toggle() }, modifier = Modifier.weight(1f)) {
                Text(if (np.playing) "暂停" else "继续")
            }
            OutlinedButton(onClick = { MediaListener.next() }, modifier = Modifier.weight(1f)) { Text("下一首") }
        }
    }
}

@Composable
private fun ControlTab() {
    val ctx = LocalContext.current
    val ui by PodsStore.state.collectAsState()
    var ringing by remember { mutableStateOf(false) }

    NowPlayingCard()

    SectionCard(ui.deviceName.ifEmpty { "AirPods" }) {
        Text(ui.status)
        val swap = ui.swapLeftRight
        val l = ui.battery[if (swap) Part.RIGHT else Part.LEFT]
        val r = ui.battery[if (swap) Part.LEFT else Part.RIGHT]
        BatteryRow("左", l); BatteryRow("右", r); BatteryRow("盒", ui.battery[Part.CASE])
        ui.meta?.let { Text("${it.name ?: ""} · ${it.model ?: ""} · 固件 ${it.firmware ?: ""}", fontSize = 12.sp) }
        Text("佩戴：${ui.ear.first.name} / ${ui.ear.second.name}", fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ui.connected || ui.connecting) {
                OutlinedButton(onClick = { startPods(ctx, PodsService.ACTION_DISCONNECT) }) { Text("断开") }
            }
            OutlinedButton(onClick = {
                if (ringing) { Ringer.stop(); ringing = false } else { Ringer.start(); ringing = true }
            }) { Text(if (ringing) "停止响铃" else "响铃定位") }
        }
    }

    val ble = ui.ble
    if (!ui.connected && ble != null) {
        SectionCard("离线电量（BLE 广播，实验）") {
            fun f(v: Int?, c: Boolean) = (v?.let { "$it%" } ?: "--") + if (c) " ⚡" else ""
            val l = if (ui.swapLeftRight) f(ble.right, ble.chargeR) else f(ble.left, ble.chargeL)
            val r = if (ui.swapLeftRight) f(ble.left, ble.chargeL) else f(ble.right, ble.chargeR)
            Text("左 $l　右 $r　盒 ${f(ble.case, ble.chargeCase)}")
            Text("信号 ${ble.rssi} dBm。取的是附近信号最强的一副 AirPods，周围有别人的可能读到别人的。", fontSize = 12.sp)
        }
    }

    if (!ui.connected) {
        SectionCard("选择已配对的设备") {
            val devices = remember(ui.status) { bondedDevices(ctx) }
            if (devices.isEmpty()) Text("没有已配对设备，或还没授予蓝牙权限。请先在系统设置里把 AirPods 配对。")
            devices.forEach { (name, addr) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(name, Modifier.weight(1f))
                    Button(enabled = !ui.connecting, onClick = { startPods(ctx, PodsService.ACTION_CONNECT, addr) }) { Text("连接") }
                }
            }
        }
    }

    SectionCard("噪声控制") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NoiseMode.entries.forEach { m ->
                FilterChip(selected = ui.noise == m, enabled = ui.connected, onClick = { PodsController.setNoise(m) }, label = { Text(m.label) })
            }
        }
        var lvl by remember(ui.adaptiveLevel) { mutableStateOf(ui.adaptiveLevel.toFloat()) }
        Text("自适应强度：${lvl.toInt()}（0=放进更多环境音，100=更强降噪，仅自适应模式有效）", fontSize = 12.sp)
        Slider(value = lvl, onValueChange = { lvl = it }, valueRange = 0f..100f, enabled = ui.connected,
            onValueChangeFinished = { PodsController.setAdaptiveLevel(lvl.toInt()) })
        ToggleRow("对话感知（AirPods 端）", ui.convAware == true) { if (ui.connected) PodsController.setConvAware(it) }
    }

    SectionCard("耳机调节 / 通透细调") {
        Text(
            "增音、音调、平衡通过 AAP 控制项 0x33 下发；「降低环境噪声」与「自我声音增音」走 ATT 通道，本版本尚未接入。",
            fontSize = 11.sp
        )
        LabeledSlider("增音", ui.assistAmp, ui.connected) { PodsController.setAssist(it, ui.assistTone, ui.assistBalance) }
        LabeledSlider("音调", ui.assistTone, ui.connected) { PodsController.setAssist(ui.assistAmp, it, ui.assistBalance) }
        LabeledSlider("平衡", ui.assistBalance, ui.connected) { PodsController.setAssist(ui.assistAmp, ui.assistTone, it) }
    }

    SectionCard("触控") {
        Text("长按耳机柄的动作", fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AapCtl.CLICK_HOLD_LABELS.forEachIndexed { i, label ->
                FilterChip(
                    selected = ui.clickHold == i,
                    enabled = ui.connected,
                    onClick = { PodsController.setClickHold(i) },
                    label = { Text(label) }
                )
            }
        }
        Text("取值顺序按 Apple 设置页推断，耳机回包后选中项会自动纠正。", fontSize = 11.sp)
    }

    SectionCard("听力保护") {
        ToggleRow("降低高音量 / 听力保护", ui.hearingProtect) {
            if (ui.connected) PodsController.setHearingProtect(it)
        }
        Text("上限等级：${if (ui.ppeCap == 0) "未设置" else "档 ${ui.ppeCap}"}", fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 2, 3).forEach { lv ->
                FilterChip(
                    selected = ui.ppeCap == lv,
                    enabled = ui.connected,
                    onClick = { PodsController.setPpeCap(lv) },
                    label = { Text("档 $lv") }
                )
            }
        }
        Text("Pro 3 的 EN 352 保护把上限压到 82 dBA；这里下发的是耳机端等级，具体分贝由固件决定。", fontSize = 11.sp)
    }

    SectionCard("自动化") {
        ToggleRow("摘下耳机自动暂停 / 戴上恢复", ui.autoPause) { v -> PodsStore.setting { it.copy(autoPause = v) } }
        ToggleRow("摘下任意一只就暂停", ui.pauseOnAnyRemoval) { v -> PodsStore.setting { it.copy(pauseOnAnyRemoval = v) } }
        ToggleRow("你说话时自动降低媒体音量", ui.caDuck) { v -> PodsStore.setting { it.copy(caDuck = v) } }
        ToggleRow("交换左右电量显示（若与实际相反）", ui.swapLeftRight) { v -> PodsStore.setting { it.copy(swapLeftRight = v) } }
        ToggleRow("待命模式：AirPods 连上手机后自动接管（常驻通知）", ui.standby) { on ->
            startPods(ctx, if (on) PodsService.ACTION_STANDBY else PodsService.ACTION_STOP_STANDBY)
        }
        if (ui.standby && ui.deviceAddress.isEmpty()) Text("待命需要先手动连接成功一次，用来记住你的 AirPods。", fontSize = 12.sp)
        ToggleRow("连不上时用 BLE 广播读取电量（实验）", ui.bleFallback) { v -> PodsStore.setting { it.copy(bleFallback = v) } }
        Text("小米系统请把本 App 设为「无限制」省电策略并允许自启动，否则待命模式会被系统杀掉。", fontSize = 12.sp)
    }

    SectionCard("重命名") {
        var name by remember { mutableStateOf("") }
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("新名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(enabled = ui.connected && name.isNotBlank(), onClick = { PodsController.rename(name) }) { Text("应用") }
        Text("改名后需要在系统里取消配对再重新配对，名字才会在安卓端生效。", fontSize = 12.sp)
    }
}

@Composable
private fun EffectsTab() {
    val ctx = LocalContext.current
    val fx by Effects.ui.collectAsState()
    val ui by PodsStore.state.collectAsState()

    SectionCard("均衡器 / 音效") {
        ToggleRow("启用", fx.enabled) { Effects.setEnabled(it) }
        Text("已挂载的播放器音频会话：${fx.sessions}　全局会话：${when (fx.globalAttached) { true -> "可用"; false -> "被系统拒绝"; null -> "未尝试" }}", fontSize = 12.sp)
        Text("只对会广播音频会话的播放器生效（Spotify、YouTube Music、多数本地播放器）。若系统自带的小米音效 / 杜比处于开启状态，可能与之冲突。", fontSize = 12.sp)
        Effects.presetNames.chunked(3).forEach { rowPresets ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowPresets.forEach { preset ->
                    FilterChip(selected = fx.preset == preset, onClick = { Effects.setPreset(preset) }, label = { Text(preset) })
                }
            }
        }
        fx.freqsHz.forEachIndexed { i, hz ->
            val v = fx.bands.getOrElse(i) { 0 }
            Text("${if (hz >= 1000) "%.1f kHz".format(hz / 1000f) else "$hz Hz"}：${"%+.1f".format(v / 100f)} dB", fontSize = 12.sp)
            Slider(value = v.toFloat(), onValueChange = { Effects.setBand(i, it.toInt()) }, valueRange = fx.minMb.toFloat()..fx.maxMb.toFloat())
        }
        Text("低音增强：${fx.bass / 10}%", fontSize = 12.sp)
        Slider(value = fx.bass.toFloat(), onValueChange = { Effects.setBass(it.toInt()) }, valueRange = 0f..1000f)
        Text("虚拟环绕：${fx.virt / 10}%", fontSize = 12.sp)
        Slider(value = fx.virt.toFloat(), onValueChange = { Effects.setVirt(it.toInt()) }, valueRange = 0f..1000f)
    }

    SectionCard("耳机端均衡器") {
        ToggleRow("启用（写入耳机，对所有播放器生效）", ui.eqOn) {
            PodsController.setEq(it, ui.eqLow, ui.eqMid, ui.eqHigh)
        }
        LabeledSlider("低频", ui.eqLow, ui.connected) { PodsController.setEq(ui.eqOn, it, ui.eqMid, ui.eqHigh) }
        LabeledSlider("中频", ui.eqMid, ui.connected) { PodsController.setEq(ui.eqOn, ui.eqLow, it, ui.eqHigh) }
        LabeledSlider("高频", ui.eqHigh, ui.connected) { PodsController.setEq(ui.eqOn, ui.eqLow, ui.eqMid, it) }
        Text("与上方系统级 EQ 是两套：这里改的是耳机内部 EQ（opcode 0x63），对所有播放器生效。", fontSize = 11.sp)
    }

    SectionCard("系统空间音频状态（只读）") {
        Text(spatializerInfo(ctx), fontSize = 12.sp)
        Text("Android 的空间音频由系统控制，普通 App 无法替你打开或喂入 AirPods 的头部追踪数据。可以去系统设置里查看。", fontSize = 12.sp)
        OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("打开系统声音设置") }
    }
}

private fun spatializerInfo(ctx: Context): String = try {
    val sp = ctx.getSystemService(AudioManager::class.java).spatializer
    "可用：${sp.isAvailable}　已开启：${sp.isEnabled}　沉浸级别：${sp.immersiveAudioLevel}　头部追踪器：${sp.isHeadTrackerAvailable}"
} catch (t: Throwable) { "读取失败：${t.message}" }

@Composable
private fun HeadTab() {
    val ctx = LocalContext.current
    val ui by PodsStore.state.collectAsState()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    val nod = remember(ui.logs.size, ui.head) { Gestures.nod }
    val shake = remember(ui.logs.size, ui.head) { Gestures.shake }
    val learning = Gestures.learning

    SectionCard("头部传感器跟踪") {
        Text("此页显示 AirPods 回传的原始朝向与加速度，并用于手势识别；它不会开启 Android 系统空间音频。", fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = ui.connected && !ui.headTracking, onClick = { PodsController.headTracking(true) }) { Text("开始") }
            OutlinedButton(enabled = ui.connected && ui.headTracking, onClick = { PodsController.headTracking(false) }) { Text("停止") }
        }
        val h = ui.head
        val receivedAt = ui.headUpdatedAtMs?.let {
            java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(it))
        }
        val trackingStatus = when {
            !ui.connected -> "请先连接 AirPods。"
            !ui.headTracking -> "跟踪未启动，点击「开始」请求传感器数据。"
            h == null -> "已发送启动请求，尚未收到数据；若一直如此，请检查耳机型号/固件及 AAP 控制连接。"
            else -> "已收到传感器数据 · 最近更新 $receivedAt"
        }
        Text(trackingStatus, fontSize = 12.sp)
        fun f(v: Int) = "%.2f".format(v / 1000f)
        Text(
            if (h == null) "朝向与加速度：等待数据"
            else "朝向 1/2/3：${f(h.o1)} / ${f(h.o2)} / ${f(h.o3)}\n加速度 水平/垂直：${f(h.ax)} / ${f(h.ay)}"
        )
        if (ui.headRaw.isNotEmpty()) {
            Text("最近一帧 0x0017：${ui.headRaw.take(160)}", fontSize = 10.sp)
            OutlinedButton(onClick = {
                val fields = Aap.parseHeadFields(ui.headRaw)
                val map = fields?.let { HeadCodec.calibrate(it) }
                PodsStore.log(
                    if (map == null) "字段校准失败：这一帧解不出 3 个以上数值字段"
                    else "已固化头部字段映射 ${map.encode()}（o1,o2,o3,ax,ay）"
                )
            }) { Text("校准字段映射") }
        }
    }

    SectionCard("心率（Pro 3）") {
        ToggleRow("开启心率传感", ui.hrm) { if (ui.connected) PodsController.setHrm(it) }
        Text(
            "开关通过 AAP 控制项 0x30 下发。心率数据流的 opcode 尚未确认，开启后只会把未知帧写进诊断日志。",
            fontSize = 11.sp
        )
    }

    SectionCard("点头 / 摇头手势（实验）") {
        Text("朝向数值的轴向和单位没有公开定义，所以需要先各示范一次：点「录入」后，在 3 秒内大幅度重复做动作。", fontSize = 12.sp)
        Text("点头：${if (nod == null) "未录入" else "已录入（轴 ${nod.axis + 1}）"}　摇头：${if (shake == null) "未录入" else "已录入（轴 ${shake.axis + 1}）"}")
        if (learning != null) Text("录入${if (learning == "nod") "点头" else "摇头"}中，请重复动作…")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = ui.connected && learning == null, onClick = {
                if (!ui.headTracking) PodsController.headTracking(true)
                Gestures.startLearn("nod")
            }) { Text("录入点头") }
            Button(enabled = ui.connected && learning == null, onClick = {
                if (!ui.headTracking) PodsController.headTracking(true)
                Gestures.startLearn("shake")
            }) { Text("录入摇头") }
        }
        OutlinedButton(onClick = { Gestures.clear() }) { Text("清除录入") }
        ToggleRow("来电时点头接听 / 摇头拒接", ui.gestureCalls) { on ->
            PodsStore.setting { it.copy(gestureCalls = on) }
            if (on) launcher.launch(arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS))
        }
        Text("授权电话权限后，如手势没反应，请断开再连接一次。来电响铃时才会自动开启头部追踪。", fontSize = 12.sp)
    }
}

@Composable
private fun DiagTab() {
    val ctx = LocalContext.current
    val ui by PodsStore.state.collectAsState()
    val info = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）\n补丁 ${Build.VERSION.SECURITY_PATCH}\n${Build.DISPLAY}"
    fun copy(text: String) {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("log", text))
    }
    SectionCard("设备信息") { Text(info, fontSize = 12.sp) }
    SectionCard("Shizuku 特权通道") {
        val self = remember { SelfCheck.run() }
        Text("状态：${ShizukuBridge.state().label}　L2CAP：${PrivilegedBluetooth.capabilityLabel()}", fontSize = 12.sp)
        Text(
            "当前通道：${ui.transport.label}" + if (ui.transportDegraded) "（降级运行：Shizuku 已断开，会话仍在跑）" else "",
            fontSize = 12.sp
        )
        Text("启动自检：${self.summary}", fontSize = 11.sp)
        Text(
            "授权后可做三件事：以 shell 身份建立 L2CAP（越过 BLUETOOTH_PRIVILEGED 检查）、静默授予蓝牙权限、把本 App 加进 doze 白名单。",
            fontSize = 11.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                ShizukuBridge.requestPermission(1001) { ok ->
                    PodsStore.update { it.copy(shizuku = ShizukuBridge.state().label) }
                    PodsStore.log(if (ok) "Shizuku 授权成功" else "Shizuku 授权未通过")
                }
            }) { Text("授权") }
            OutlinedButton(onClick = {
                Thread {
                    // 只静默授予蓝牙两项：它们决定了「能不能用」。
                    // 电话权限涉及来电接管，仍走系统弹窗由用户自己点，避免用 shell 绕过知情。
                    val perms = listOf(
                        Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.BLUETOOTH_SCAN
                    )
                    val failed = ShizukuBridge.grantRuntime(ctx.packageName, perms)
                    // 命令没报错不等于真的授予了，必须回查系统状态。
                    val stillMissing = perms.filter {
                        ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED
                    }
                    PodsStore.log(
                        "静默授权：命令失败 ${failed.size} 项，回查仍缺 " +
                            stillMissing.joinToString().ifEmpty { "无" }
                    )
                    PodsStore.update { it.copy(shizuku = ShizukuBridge.state().label) }
                }.start()
            }) { Text("授予蓝牙权限") }
        }
        OutlinedButton(onClick = {
            PrivilegedBluetooth.resetCapability()
            PodsStore.log("已重置 Shizuku 通道探测缓存，下次连接会重新尝试")
        }) { Text("重置通道探测缓存") }
    }
    SectionCard("连接日志") {
        Button(onClick = {
            val probe = AapLink { }.probe()
            copy("PodsBridge 诊断报告\n$info\n状态：${ui.status}\n\n$probe\n\n" + ui.logs.joinToString("\n"))
        }) { Text("复制完整诊断报告") }
        OutlinedButton(onClick = { PodsStore.log(AapLink { PodsStore.log(it) }.probe()) }) { Text("探测蓝牙接口") }
        OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("打开系统蓝牙设置") }
        Text(if (ui.logs.isEmpty()) "暂无日志" else ui.logs.takeLast(80).joinToString("\n"), fontSize = 11.sp)
    }
}
