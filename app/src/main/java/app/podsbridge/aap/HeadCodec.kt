package app.podsbridge.aap

import app.podsbridge.Prefs
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 把 0x0017 的 protobuf 字段表映射成 HeadSample。
 *
 * 字段号 → 语义的对应关系没有公开文档，且不同固件可能不同，所以这里不写死：
 * 优先用「校准」时记录到本地的映射；没有映射时退化为「按字段号顺序取前 3 个数值字段」，
 * 因为 protobuf 通常按声明顺序编码。数值统一放大 1000 倍存成 Int，保留小数精度。
 */
object HeadCodec {

    data class FieldMap(val o1: Int, val o2: Int, val o3: Int, val ax: Int, val ay: Int) {
        fun encode() = "$o1,$o2,$o3,$ax,$ay"
        companion object {
            fun parse(s: String): FieldMap? {
                val p = s.split(",").mapNotNull { it.trim().toIntOrNull() }
                return if (p.size == 5) FieldMap(p[0], p[1], p[2], p[3], p[4]) else null
            }
        }
    }

    private const val KEY = "head_map"

    fun loadMap(): FieldMap? = FieldMap.parse(Prefs.str(KEY, ""))
    fun saveMap(m: FieldMap) = Prefs.putStr(KEY, m.encode())

    /** 字段号 → 数值。varint 直接取；fixed32 先按 float 解释，不是有限小数再当整数。 */
    fun numbers(fields: List<ProtoReader.Field>): LinkedHashMap<Int, Double> {
        val out = LinkedHashMap<Int, Double>()
        for (f in fields) {
            when (val v = f.value) {
                is ProtoReader.Value.Varint -> out[f.number] = v.v.toDouble()
                is ProtoReader.Value.Fixed32 -> {
                    val asFloat = Float.fromBits(v.v)
                    out[f.number] =
                        if (asFloat.isFinite() && abs(asFloat) < 1e5f) asFloat.toDouble() else v.v.toDouble()
                }
                is ProtoReader.Value.Fixed64 -> out[f.number] = v.v.toDouble()
                is ProtoReader.Value.Bytes -> Unit
            }
        }
        return out
    }

    fun decode(fields: List<ProtoReader.Field>, map: FieldMap? = loadMap()): HeadSample? {
        val n = numbers(fields)
        if (n.size < 3) return null
        val keys = n.keys.toList()
        val o1 = map?.let { n[it.o1] } ?: n[keys[0]]
        val o2 = map?.let { n[it.o2] } ?: n[keys[1]]
        val o3 = map?.let { n[it.o3] } ?: n[keys[2]]
        if (o1 == null || o2 == null || o3 == null) return null
        val ax = map?.let { n[it.ax] } ?: keys.getOrNull(3)?.let { n[it] } ?: 0.0
        val ay = map?.let { n[it.ay] } ?: keys.getOrNull(4)?.let { n[it] } ?: 0.0
        return HeadSample(q(o1), q(o2), q(o3), q(ax), q(ay))
    }

    /** 诊断页展示用：`1=1240 2=-318 3=96 …` */
    fun describe(fields: List<ProtoReader.Field>): String = fields.joinToString(" ") { f ->
        val v = when (val x = f.value) {
            is ProtoReader.Value.Varint -> x.v.toString()
            is ProtoReader.Value.Fixed32 -> x.v.toString()
            is ProtoReader.Value.Fixed64 -> x.v.toString()
            is ProtoReader.Value.Bytes -> "[${x.v.size}B]"
        }
        "${f.number}=$v"
    }

    /** 首次拿到真实帧时，把当前字段号顺序固化成映射，后续不再靠猜测。 */
    fun calibrate(fields: List<ProtoReader.Field>): FieldMap? {
        val keys = numbers(fields).keys.toList()
        if (keys.size < 3) return null
        val m = FieldMap(
            keys[0], keys[1], keys[2],
            keys.getOrNull(3) ?: keys[0],
            keys.getOrNull(4) ?: keys[1]
        )
        saveMap(m)
        return m
    }

    /** 统一放大 1000 倍保留小数位，并夹在 ±1e5 内，避免 Gestures 的峰峰值相减溢出。 */
    private fun q(v: Double): Int = (v.coerceIn(-1e5, 1e5) * 1000.0).roundToInt()
}
