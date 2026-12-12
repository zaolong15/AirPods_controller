package app.podsbridge.aap

/**
 * 极简 protobuf wire-format 读取器。
 *
 * AAP 的 0x0017（头部追踪）载荷是 protobuf：字段以 `(字段号 << 3) | wireType` 开头，
 * varint 的字节数随数值大小变化（127 以内 1 字节，128 以上 2 字节…），
 * 因此同一条消息在不同采样点上的长度和偏移都会漂移，不能用固定下标读取。
 */
class ProtoReader(
    private val b: ByteArray,
    private var pos: Int = 0,
    private val end: Int = b.size
) {
    sealed interface Value {
        data class Varint(val v: Long) : Value
        data class Fixed32(val v: Int) : Value
        data class Fixed64(val v: Long) : Value
        data class Bytes(val v: ByteArray) : Value
    }

    data class Field(val number: Int, val value: Value)

    fun readAll(): List<Field> {
        val out = ArrayList<Field>(8)
        while (pos < end) {
            val key = readVarint() ?: break
            val number = (key ushr 3).toInt()
            val wire = (key and 0x7L).toInt()
            if (number <= 0) break
            val value = when (wire) {
                0 -> readVarint()?.let { Value.Varint(it) }
                1 -> readFixed64()?.let { Value.Fixed64(it) }
                2 -> readBytes()?.let { Value.Bytes(it) }
                5 -> readFixed32()?.let { Value.Fixed32(it) }
                else -> null
            } ?: break
            out.add(Field(number, value))
        }
        return out
    }

    private fun readVarint(): Long? {
        var shift = 0
        var result = 0L
        while (shift < 64) {
            if (pos >= end) return null
            val x = b[pos++].toInt() and 0xFF
            result = result or ((x and 0x7F).toLong() shl shift)
            if (x and 0x80 == 0) return result
            shift += 7
        }
        return null
    }

    private fun readFixed32(): Int? {
        if (pos + 4 > end) return null
        val v = (b[pos].toInt() and 0xFF) or
            ((b[pos + 1].toInt() and 0xFF) shl 8) or
            ((b[pos + 2].toInt() and 0xFF) shl 16) or
            ((b[pos + 3].toInt() and 0xFF) shl 24)
        pos += 4
        return v
    }

    private fun readFixed64(): Long? {
        if (pos + 8 > end) return null
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[pos + i].toLong() and 0xFF)
        pos += 8
        return v
    }

    private fun readBytes(): ByteArray? {
        val len = readVarint() ?: return null
        if (len < 0 || len > Int.MAX_VALUE) return null
        val n = len.toInt()
        if (pos + n > end) return null
        val out = b.copyOfRange(pos, pos + n)
        pos += n
        return out
    }
}
