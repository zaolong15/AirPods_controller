package app.podsbridge

import app.podsbridge.aap.*
import app.podsbridge.ble.BleReading
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class PodsUi(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val status: String = "未连接",
    val deviceName: String = "",
    val deviceAddress: String = "",
    val battery: Map<Part, Battery> = emptyMap(),
    val ear: Pair<Ear, Ear> = Ear.UNKNOWN to Ear.UNKNOWN,
    val noise: NoiseMode? = null,
    val convAware: Boolean? = null,
    val adaptiveLevel: Int = 50,
    // 耳机端参数，收到回包后才更新；未确认前保持默认值
    val eqOn: Boolean = false,
    val eqLow: Int = 50,
    val eqMid: Int = 50,
    val eqHigh: Int = 50,
    val clickHold: Int = 0,
    val hearingProtect: Boolean = false,
    val ppeCap: Int = 0,
    val hrm: Boolean = false,
    val assistAmp: Int = 50,
    val assistTone: Int = 50,
    val assistBalance: Int = 50,
    val meta: Meta? = null,
    val head: HeadSample? = null,
    val headUpdatedAtMs: Long? = null,
    val headTracking: Boolean = false,
    /** 最近一帧 0x0017 的原始十六进制，用于校准字段映射。 */
    val headRaw: String = "",
    val logs: List<String> = emptyList(),
    val ble: BleReading? = null,
    /** Shizuku 通道状态，展示在诊断页。 */
    val shizuku: String = "未检测",
    /** 本次连接实际走的通道；transportDegraded 表示 Shizuku 掉线后仍在跑。 */
    val transport: Transport = Transport.NONE,
    val transportDegraded: Boolean = false,
    // 持久化设置
    val autoPause: Boolean = true,
    val pauseOnAnyRemoval: Boolean = false,
    val caDuck: Boolean = true,
    val swapLeftRight: Boolean = false,
    val standby: Boolean = false,
    val bleFallback: Boolean = true,
    val gestureCalls: Boolean = false,
)

object PodsStore {
    val state = MutableStateFlow(PodsUi())

    /** 运行时状态更新（不落盘）。 */
    fun update(f: (PodsUi) -> PodsUi) = state.update(f)

    /** 设置类更新：同时写入本地存储。 */
    fun setting(f: (PodsUi) -> PodsUi) {
        state.update(f)
        val s = state.value
        Prefs.putBool("autoPause", s.autoPause)
        Prefs.putBool("pauseAny", s.pauseOnAnyRemoval)
        Prefs.putBool("caDuck", s.caDuck)
        Prefs.putBool("swapLR", s.swapLeftRight)
        Prefs.putBool("standby", s.standby)
        Prefs.putBool("bleFallback", s.bleFallback)
        Prefs.putBool("gestureCalls", s.gestureCalls)
    }

    fun load() {
        state.update {
            it.copy(
                autoPause = Prefs.bool("autoPause", true),
                pauseOnAnyRemoval = Prefs.bool("pauseAny", false),
                caDuck = Prefs.bool("caDuck", true),
                swapLeftRight = Prefs.bool("swapLR", false),
                standby = Prefs.bool("standby", false),
                bleFallback = Prefs.bool("bleFallback", true),
                gestureCalls = Prefs.bool("gestureCalls", false),
                deviceAddress = Prefs.str("addr", ""),
                deviceName = Prefs.str("name", ""),
            )
        }
    }

    fun rememberDevice(name: String, addr: String) {
        Prefs.putStr("addr", addr)
        Prefs.putStr("name", name)
    }

    fun log(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        state.update { it.copy(logs = (it.logs + "[$t] $msg").takeLast(300)) }
    }
}

/** UI 与 Service 之间的轻量桥。 */
object PodsController {
    @Volatile var link: AapLink? = null

    fun setNoise(m: NoiseMode) {
        val active = link
        if (active?.isConnected != true) {
            PodsStore.log("未发送降噪指令：AAP 控制通道未连接")
            return
        }
        PodsStore.log("请求切换降噪模式：${m.label}（等待 AirPods 确认）")
        active.send(Aap.setNoiseMode(m))
    }

    fun cycleNoise() {
        val order = listOf(NoiseMode.ANC, NoiseMode.TRANSPARENCY, NoiseMode.ADAPTIVE, NoiseMode.OFF)
        val cur = PodsStore.state.value.noise
        val next = order[(order.indexOf(cur) + 1).mod(order.size)]
        setNoise(next)
    }

    fun setAdaptiveLevel(v: Int) {
        link?.send(Aap.setAdaptiveLevel(v))
        PodsStore.update { it.copy(adaptiveLevel = v) }
    }

    fun setConvAware(on: Boolean) {
        link?.send(Aap.setConversationAwareness(on))
        PodsStore.update { it.copy(convAware = on) }
    }

    fun rename(name: String) {
        if (name.isNotBlank()) link?.send(Aap.rename(name.trim()))
    }

    /** 耳机端均衡器：低/中/高三段 0–100，state=2 表示启用。 */
    fun setEq(on: Boolean, low: Int, mid: Int, high: Int) {
        link?.send(AapCtl.customEq(on, low, mid, high))
        PodsStore.update { it.copy(eqOn = on, eqLow = low, eqMid = mid, eqHigh = high) }
        PodsStore.log("耳机端 EQ：${if (on) "开" else "关"} L$low M$mid H$high")
    }

    /** 长按柄动作。取值按 Apple 设置页顺序推断，回包会纠正。 */
    fun setClickHold(index: Int) {
        link?.send(AapCtl.pkt(AapCtl.CLICK_HOLD, index))
        PodsStore.update { it.copy(clickHold = index) }
        PodsStore.log("长按柄：${AapCtl.CLICK_HOLD_LABELS.getOrElse(index) { "未知($index)" }}")
    }

    fun setHearingProtect(on: Boolean) {
        link?.send(AapCtl.onOff(AapCtl.PPE_TOGGLE, on))
        PodsStore.update { it.copy(hearingProtect = on) }
        PodsStore.log("听力保护：${if (on) "开" else "关"}")
    }

    fun setPpeCap(level: Int) {
        link?.send(AapCtl.pkt(AapCtl.PPE_CAP, level))
        PodsStore.update { it.copy(ppeCap = level) }
    }

    fun setHrm(on: Boolean) {
        link?.send(AapCtl.onOff(AapCtl.HRM, on))
        PodsStore.update { it.copy(hrm = on) }
        PodsStore.log("心率传感：${if (on) "已请求开启，等待数据流" else "已请求关闭"}")
    }

    /** 耳机调节：增音 / 音调 / 平衡，各 0–100。 */
    fun setAssist(amp: Int, tone: Int, balance: Int) {
        link?.send(AapCtl.pkt(AapCtl.HEARING_ASSIST, amp, tone, balance, 0))
        PodsStore.update { it.copy(assistAmp = amp, assistTone = tone, assistBalance = balance) }
    }

    fun headTracking(on: Boolean) {
        val active = link
        if (active?.isConnected != true) {
            PodsStore.log("未发送头部跟踪指令：AAP 控制通道未连接")
            return
        }
        active.send(if (on) Aap.START_HEAD_TRACKING else Aap.STOP_HEAD_TRACKING)
        PodsStore.log(if (on) "已请求头部数据流，等待 AirPods 传感器回包" else "已请求停止头部数据流")
        PodsStore.update {
            it.copy(headTracking = on, head = if (on) null else it.head, headUpdatedAtMs = if (on) null else it.headUpdatedAtMs)
        }
    }
}
