package app.podsbridge.shizuku

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.ParcelUuid
import app.podsbridge.Prefs
import java.lang.reflect.Method

/**
 * 以 shell 身份调用 IBluetooth 建立 L2CAP 通道。
 *
 * 普通应用即使反射成功，也会在系统侧被 BLUETOOTH_PRIVILEGED 签名权限挡住；
 * 经 Shizuku 代理后调用以 shell uid 进入 bluetooth 进程，这道检查才会通过。
 *
 * IBluetooth 的 l2cap 方法签名随 Android 版本变化（有的叫 createL2capChannel、
 * 有的多一个 AttributionSource 参数），所以这里不写死方法名与参数表：
 * 先枚举、再按参数类型装配、失败就整体回退到反射构造器方案。
 * 探测结果写进本地，避免每次连接都重试一遍。
 */
object PrivilegedBluetooth {

    private const val KEY = "shizuku_l2cap"
    private const val UNKNOWN = -1
    private const val NO = 0
    private const val YES = 1

    private fun cached(): Int = Prefs.int(KEY, UNKNOWN)
    private fun cache(v: Int) = Prefs.putInt(KEY, v)

    fun resetCapability() = Prefs.putInt(KEY, UNKNOWN)

    /**
     * 建链成功且**收到回包**后才写 YES。
     * 「反射/代理没抛异常」不等于通道可用，只有真的通上话才算数。
     */
    fun markVerified() = cache(YES)

    /** 建链成功但没回包：可能是偶发（耳机忙），退回「未探测」，下次再试。 */
    fun markUnverified() = cache(UNKNOWN)

    fun capabilityLabel(): String = when (cached()) {
        YES -> "可用（已验证）"
        NO -> "不可用（已回退）"
        else -> "未探测"
    }

    private fun proxy(): Any? {
        val binder: IBinder = ShizukuBridge.serviceBinder("bluetooth_manager") ?: return null
        return runCatching {
            val stub = Class.forName("android.bluetooth.IBluetooth\$Stub")
            stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        }.getOrNull()
    }

    private fun candidates(): List<Method> {
        val p = proxy() ?: return emptyList()
        return runCatching {
            p.javaClass.methods.filter {
                it.name.contains("l2cap", true) &&
                    ParcelFileDescriptor::class.java.isAssignableFrom(it.returnType)
            }
        }.getOrDefault(emptyList<Method>())
    }

    /** 诊断页用：把 IBluetooth 上与 l2cap 相关的方法签名原样列出来。 */
    fun probe(): String {
        if (!ShizukuBridge.isReady()) return "Shizuku 未就绪"
        val p = proxy() ?: return "取不到 bluetooth_manager"
        return runCatching {
            val all = p.javaClass.methods.filter { it.name.contains("l2cap", true) }
            if (all.isEmpty()) "IBluetooth 无 l2cap 方法（本机版本未开放）"
            else all.joinToString("\n") { it.toString() }
        }.getOrElse { "探测失败：${it.message}" }
    }

    /** 返回已连接的 L2CAP socket；任何一步不成立就返回 null，由调用方回退。 */
    @SuppressLint("MissingPermission")
    fun openL2cap(device: BluetoothDevice, psm: Int): BluetoothSocket? {
        if (!ShizukuBridge.isReady()) return null
        if (cached() == NO) return null
        val p = proxy() ?: return null
        for (m in candidates()) {
            val args = buildArgs(m, device, psm) ?: continue
            val pfd = runCatching { m.invoke(p, *args) }.getOrNull() as? ParcelFileDescriptor ?: continue
            val sock = wrap(pfd, device, psm)
            if (sock != null) return sock
            runCatching { pfd.close() }
        }
        cache(NO)
        return null
    }

    /** 只接受能无歧义装配的参数表：int→psm、String→地址、AttributionSource→null。 */
    private fun buildArgs(m: Method, device: BluetoothDevice, psm: Int): Array<Any?>? {
        val types = m.parameterTypes
        if (types.count { it == Int::class.javaPrimitiveType } > 1) return null
        val out = ArrayList<Any?>(types.size)
        for (t in types) {
            when {
                t == Int::class.javaPrimitiveType -> out.add(psm)
                t == String::class.java -> out.add(device.address)
                t == Boolean::class.javaPrimitiveType -> out.add(false)
                t.name.endsWith("AttributionSource") -> out.add(null)
                else -> return null
            }
        }
        return out.toTypedArray()
    }

    /** 把系统侧返回的 fd 包成 BluetoothSocket，后续读写与普通 socket 一致。 */
    private fun wrap(pfd: ParcelFileDescriptor, device: BluetoothDevice, psm: Int): BluetoothSocket? =
        runCatching {
            val c = BluetoothSocket::class.java.getDeclaredConstructor(
                ParcelFileDescriptor::class.java, BluetoothDevice::class.java,
                Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType, ParcelUuid::class.java
            )
            c.isAccessible = true
            c.newInstance(pfd, device, 3, false, false, psm, null) as BluetoothSocket
        }.getOrNull()
}
