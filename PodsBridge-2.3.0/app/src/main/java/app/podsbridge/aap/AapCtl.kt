package app.podsbridge.aap

/**
 * AAP 控制命令（opcode 0x0009）的 identifier 表与打包器。
 *
 * 取值来自 LibrePods 公开的 AACP 逆向定义（GPL-3.0），此处只复用协议常量，
 * 未复制其实现代码。控制包固定 11 字节：`04 00 04 00 09 00 <id> <v0..v3>`，
 * 布尔量统一 0x01=开 / 0x02=关（与既有的对话感知一致）。
 */
object AapCtl {
    const val NOISE = 0x0D
    const val RENAME = 0x1A
    const val CONV_AWARE = 0x28
    const val ADAPTIVE = 0x2E

    /** 长按柄动作 */
    const val CLICK_HOLD = 0x16
    /** 单击/双击/三击/长按的自定义位掩码 */
    const val STEM_CONFIG = 0x39
    /** 耳机调节：增音 / 音调 / 平衡 / 保留位 */
    const val HEARING_ASSIST = 0x33
    /** 听力保护开关 */
    const val PPE_TOGGLE = 0x37
    /** 听力保护上限等级 */
    const val PPE_CAP = 0x38
    /** 心率传感开关 */
    const val HRM = 0x30

    fun pkt(id: Int, vararg v: Int): ByteArray {
        val out = byteArrayOf(4, 0, 4, 0, 0x09, 0, id.toByte(), 0, 0, 0, 0)
        for (i in 0 until minOf(v.size, 4)) out[7 + i] = v[i].toByte()
        return out
    }

    fun onOff(id: Int, on: Boolean) = pkt(id, if (on) 1 else 2)

    /** 耳机端自定义均衡器：opcode 0x63，13 字节，state=2 表示启用。 */
    fun customEq(on: Boolean, low: Int, mid: Int, high: Int) = byteArrayOf(
        4, 0, 4, 0, 0x63, 0, 0x05, 0, 0x01,
        (if (on) 2 else 1).toByte(),
        low.coerceIn(0, 100).toByte(),
        mid.coerceIn(0, 100).toByte(),
        high.coerceIn(0, 100).toByte()
    )

    /** 长按柄的两种取值。取值顺序按 Apple 设置页的排列推断，回包会纠正。 */
    val CLICK_HOLD_LABELS = listOf("噪声控制", "Siri")
}
