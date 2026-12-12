package app.podsbridge.aap

enum class NoiseMode(val code: Int, val label: String) {
    OFF(1, "关闭"), ANC(2, "降噪"), TRANSPARENCY(3, "通透"), ADAPTIVE(4, "自适应");

    companion object {
        fun from(code: Int): NoiseMode? = entries.firstOrNull { it.code == code }
    }
}

enum class Part { LEFT, RIGHT, CASE }
enum class Charge { UNKNOWN, CHARGING, DISCHARGING, DISCONNECTED }
enum class Ear { IN_EAR, OUT, IN_CASE, UNKNOWN }

data class Battery(val level: Int, val charge: Charge)
data class Meta(val name: String?, val model: String?, val manufacturer: String?, val serial: String?, val firmware: String?)
data class HeadSample(val o1: Int, val o2: Int, val o3: Int, val ax: Int, val ay: Int)

sealed interface AapEvent {
    data class Batt(val parts: Map<Part, Battery>) : AapEvent
    data class Noise(val mode: NoiseMode?, val raw: Int) : AapEvent
    data class EarDet(val primary: Ear, val secondary: Ear) : AapEvent
    data class CaLevel(val level: Int) : AapEvent
    data class CaEnabled(val on: Boolean) : AapEvent
    data class AdaptiveLvl(val level: Int) : AapEvent
    data class Metadata(val meta: Meta) : AapEvent
    data class Head(val sample: HeadSample, val raw: String = "") : AapEvent
    /** 0x0017 收到了但解不出字段：原样保留整帧，供诊断页定位字段号。 */
    data class HeadRaw(val hex: String) : AapEvent
    /** 通用控制回包：id 见 AapCtl，values 最多 4 字节。 */
    data class Ctl(val id: Int, val values: List<Int>) : AapEvent
    /** 耳机端自定义均衡器回包（opcode 0x63）。 */
    data class CustomEq(val on: Boolean, val low: Int, val mid: Int, val high: Int) : AapEvent
    data class Other(val opcode: Int, val hex: String) : AapEvent
}

/** Apple Accessory Protocol：L2CAP PSM 0x1001。字节定义来自 LibrePods 的 AAP Definitions（AirPods Pro 2 USB-C 固件 7A305）。 */
object Aap {
    const val PSM = 0x1001

    private fun h(s: String): ByteArray =
        s.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    val HANDSHAKE = h("00 00 04 00 01 00 02 00 00 00 00 00 00 00 00 00")
    val ENABLE_FEATURES = h("04 00 04 00 4D 00 FF 00 00 00 00 00 00 00")
    val REQUEST_NOTIFICATIONS = h("04 00 04 00 0F 00 FF FF FF FF")
    val START_HEAD_TRACKING = h("04 00 04 00 17 00 00 00 10 00 10 00 08 A1 02 42 0B 08 0E 10 02 1A 05 01 40 9C 00 00")
    val STOP_HEAD_TRACKING = h("04 00 04 00 17 00 00 00 10 00 11 00 08 7E 10 02 42 0B 08 4E 10 02 1A 05 01 00 00 00 00")

    private fun control(id: Int, value: Int) =
        byteArrayOf(4, 0, 4, 0, 9, 0, id.toByte(), value.toByte(), 0, 0, 0)

    fun setNoiseMode(m: NoiseMode) = control(0x0D, m.code)
    fun setConversationAwareness(on: Boolean) = control(0x28, if (on) 1 else 2)
    fun setAdaptiveLevel(level: Int) = control(0x2E, level.coerceIn(0, 100))

    fun rename(name: String): ByteArray {
        val all = name.toByteArray(Charsets.UTF_8)
        val n = all.copyOf(minOf(all.size, 200))
        return byteArrayOf(4, 0, 4, 0, 0x1A, 0, 1, n.size.toByte(), 0) + n
    }

    private fun u(x: Byte) = x.toInt() and 0xFF
    fun hex(b: ByteArray) = b.joinToString(" ") { "%02X".format(it) }

    private fun ear(x: Byte) = when (u(x)) {
        0 -> Ear.IN_EAR
        1 -> Ear.OUT
        2 -> Ear.IN_CASE
        else -> Ear.UNKNOWN
    }

    fun parse(b: ByteArray): AapEvent? {
        if (b.size < 6) return null
        if (b[0].toInt() != 4 || b[1].toInt() != 0 || b[2].toInt() != 4 || b[3].toInt() != 0)
            return AapEvent.Other(-1, hex(b))
        val op = u(b[4]) or (u(b[5]) shl 8)
        return when (op) {
            0x0004 -> parseBattery(b)
            0x0006 -> if (b.size >= 8) AapEvent.EarDet(ear(b[6]), ear(b[7])) else null
            0x0009 -> parseControl(b)
            0x004B -> if (b.size >= 10) AapEvent.CaLevel(u(b[9])) else null
            0x001D -> parseMeta(b)
            0x0017 -> parseHead(b)
            0x0063 -> parseCustomEq(b)
            else -> AapEvent.Other(op, hex(b.copyOf(minOf(b.size, 32))))
        }
    }

    /**
     * 0x0017 的载荷是 protobuf，长度与偏移都随数值大小漂移，不能按固定下标读。
     * 子头长度没有文档，因此从 6/8/10/12 四个候选起点各试一次 protobuf 解码，
     * 第一个能解出 ≥3 个数值字段的起点即认为正确。
     */
    private fun parseHead(b: ByteArray): AapEvent {
        for (start in intArrayOf(6, 8, 10, 12)) {
            if (start >= b.size) continue
            val fields = ProtoReader(b, start).readAll()
            if (fields.size < 3) continue
            val sample = HeadCodec.decode(fields) ?: continue
            return AapEvent.Head(sample, HeadCodec.describe(fields))
        }
        return AapEvent.HeadRaw(hex(b))
    }

    fun unhex(s: String): ByteArray =
        s.trim().split(Regex("\\s+")).mapNotNull { it.toIntOrNull(16)?.toByte() }.toByteArray()

    /** 从一帧 0x0017 的十六进制原文里还原字段表，供「校准字段映射」使用。 */
    fun parseHeadFields(hexStr: String): List<ProtoReader.Field>? {
        val bytes = unhex(hexStr)
        for (start in intArrayOf(6, 8, 10, 12)) {
            if (start >= bytes.size) continue
            val f = ProtoReader(bytes, start).readAll()
            if (f.size >= 3) return f
        }
        return null
    }

    /** 已知 opcode：用于判断缓冲区里某个位置是否真的是一个包的起点，降低误切分。 */
    private val KNOWN_OPS = setOf(
        0x0001, 0x0004, 0x0006, 0x0009, 0x000D, 0x000F,
        0x0017, 0x001A, 0x001D, 0x0028, 0x002E, 0x004B, 0x0063
    )

    private fun headerAt(b: ByteArray, i: Int): Boolean =
        i + 5 < b.size &&
            b[i].toInt() == 4 && b[i + 1].toInt() == 0 &&
            b[i + 2].toInt() == 4 && b[i + 3].toInt() == 0 &&
            (u(b[i + 4]) or (u(b[i + 5]) shl 8)) in KNOWN_OPS

    /**
     * 一次 read 可能带回多个包（L2CAP 缓冲区合并），旧实现只解第一个、其余整段丢弃。
     * 这里按包头切分并逐个解析；找不到下一个包头就整段当作一个包。
     */
    fun parseAll(b: ByteArray): List<AapEvent> {
        if (b.size < 6) return emptyList()
        val out = ArrayList<AapEvent>(2)
        var start = 0
        while (start + 6 <= b.size) {
            var next = -1
            var i = start + 1
            while (i + 5 < b.size) {
                if (headerAt(b, i)) { next = i; break }
                i++
            }
            val end = if (next < 0) b.size else next
            parse(b.copyOfRange(start, end))?.let { out.add(it) }
            if (next < 0) break
            start = next
        }
        return out
    }

    private fun parseControl(b: ByteArray): AapEvent? {
        if (b.size < 8) return null
        val id = u(b[6])
        fun at(i: Int) = if (7 + i < b.size) u(b[7 + i]) else 0
        val v = at(0)
        return when (id) {
            0x0D -> AapEvent.Noise(NoiseMode.from(v), v)
            0x28 -> AapEvent.CaEnabled(v == 1)
            0x2E -> AapEvent.AdaptiveLvl(v.coerceIn(0, 100))
            0x16, 0x30, 0x37, 0x38 -> AapEvent.Ctl(id, listOf(v))
            0x33 -> AapEvent.Ctl(id, listOf(at(0), at(1), at(2), at(3)))
            else -> AapEvent.Other(0x0009, hex(b))
        }
    }

    /** 0x63：`04 00 04 00 63 00 05 00 01 <state> <low> <mid> <high>`。 */
    private fun parseCustomEq(b: ByteArray): AapEvent? {
        if (b.size < 13) return null
        return AapEvent.CustomEq(
            on = u(b[9]) == 2,
            low = u(b[10]).coerceIn(0, 100),
            mid = u(b[11]).coerceIn(0, 100),
            high = u(b[12]).coerceIn(0, 100)
        )
    }

    private fun parseBattery(b: ByteArray): AapEvent? {
        if (b.size < 7) return null
        val count = u(b[6])
        val out = LinkedHashMap<Part, Battery>()
        var i = 7
        for (n in 0 until count) {
            if (i + 4 >= b.size) break
            val part = when (u(b[i])) {
                0x04 -> Part.LEFT
                0x02 -> Part.RIGHT
                0x08 -> Part.CASE
                else -> null
            }
            val charge = when (u(b[i + 3])) {
                1 -> Charge.CHARGING
                2 -> Charge.DISCHARGING
                4 -> Charge.DISCONNECTED
                else -> Charge.UNKNOWN
            }
            if (part != null) out[part] = Battery(u(b[i + 2]).coerceIn(0, 100), charge)
            i += 5
        }
        return AapEvent.Batt(out)
    }

    private fun parseMeta(b: ByteArray): AapEvent? {
        var i = 6
        while (i < b.size) {
            var j = i
            while (j < b.size && b[j].toInt() in 0x20..0x7E) j++
            if (j - i >= 4 && j < b.size && b[j].toInt() == 0) {
                val strs = ArrayList<String>()
                var k = i
                while (k < b.size && strs.size < 5) {
                    var e = k
                    while (e < b.size && b[e].toInt() != 0) e++
                    strs.add(String(b, k, e - k, Charsets.UTF_8))
                    k = e + 1
                }
                return AapEvent.Metadata(
                    Meta(strs.getOrNull(0), strs.getOrNull(1), strs.getOrNull(2), strs.getOrNull(3), strs.getOrNull(4))
                )
            }
            i = if (j > i) j else i + 1
        }
        return null
    }
}
