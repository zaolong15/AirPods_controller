package app.podsbridge.aap

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.ParcelUuid
import org.lsposed.hiddenapibypass.HiddenApiBypass
import app.podsbridge.shizuku.PrivilegedBluetooth
import app.podsbridge.shizuku.ShizukuBridge
import java.io.OutputStream
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 通过 L2CAP PSM 0x1001 连接 AirPods。依次尝试多种建立 socket 的办法，并把每一步结果写进日志，便于在真机上诊断。 */
@SuppressLint("MissingPermission")
class AapLink(private val log: (String) -> Unit) {
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var out: OutputStream? = null
    @Volatile private var closing = false
    @Volatile private var generation = 0L
    private val sender = Executors.newSingleThreadExecutor()
    private val timer = Executors.newSingleThreadScheduledExecutor()

    var onEvent: (AapEvent) -> Unit = {}
    var onClosed: (String) -> Unit = {}

    val isConnected: Boolean get() = socket?.isConnected == true

    /** 本次连接实际走通的通道，供通知与诊断页展示。 */
    @Volatile var transport: Transport = Transport.NONE
        private set

    /** 握手后是否收到过至少一个回包。建链成功 ≠ 通道可用。 */
    @Volatile var verified: Boolean = false
        private set

    @Volatile private var firstEventAt = 0L

    private fun unlockHiddenApi() {
        runCatching { HiddenApiBypass.addHiddenApiExemptions("L") }
            .onFailure { log("HiddenApiBypass 失败: ${it.message}") }
    }

    /** 直接用 BluetoothSocket 的隐藏构造器建立经典蓝牙 L2CAP（type=3）连接。 */
    private fun ctor(d: BluetoothDevice, secure: Boolean, mitm: Boolean = false): BluetoothSocket {
        if (mitm) {
            val modern = BluetoothSocket::class.java.getDeclaredConstructor(
                BluetoothDevice::class.java, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType, ParcelUuid::class.java,
                Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType
            )
            modern.isAccessible = true
            return modern.newInstance(d, 3, secure, secure, Aap.PSM, null, true, false) as BluetoothSocket
        }
        val c = BluetoothSocket::class.java.getDeclaredConstructor(
            BluetoothDevice::class.java, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType, ParcelUuid::class.java
        )
        c.isAccessible = true
        return c.newInstance(d, 3, secure, secure, Aap.PSM, null) as BluetoothSocket
    }

    /** 阻塞调用，请在后台线程执行。每种办法最多等 8 秒。 */
    fun connect(device: BluetoothDevice): Boolean {
        close()
        closing = false
        firstEventAt = 0L
        verified = false
        transport = Transport.NONE
        val thisGeneration = generation
        unlockHiddenApi()
        val strategies = listOf<Triple<String, Transport, () -> BluetoothSocket>>(
            Triple("Shizuku 特权通道（shell 身份建 L2CAP）", Transport.SHIZUKU) {
                PrivilegedBluetooth.openL2cap(device, Aap.PSM)
                    ?: throw IllegalStateException("Shizuku 通道不可用")
            },
            Triple("隐藏构造器 L2CAP 加密（Android 16 MITM）", Transport.REFLECTION) {
                ctor(device, true, mitm = true)
            },
            Triple("隐藏构造器 L2CAP 加密", Transport.REFLECTION) { ctor(device, true) },
            Triple("隐藏构造器 L2CAP 不加密", Transport.REFLECTION) { ctor(device, false) },
        )
        for ((name, path, make) in strategies) {
            var current: BluetoothSocket? = null
            val t0 = System.currentTimeMillis()
            val watchdog = timer.schedule(Runnable {
                log("  超过 8 秒无响应，中止本次尝试")
                runCatching { current?.close() }
            }, 8, TimeUnit.SECONDS)
            try {
                log("尝试: $name")
                val sock = make()
                current = sock
                sock.connect()
                watchdog.cancel(false)
                socket = sock
                out = sock.outputStream
                startReader(sock, thisGeneration)
                handshake()
                // 建链成功不代表通道可用：等一个回包，等到才算这条通道真的活了。
                val confirmed = verify(2200)
                verified = confirmed
                transport = path
                if (path == Transport.SHIZUKU) {
                    if (confirmed) PrivilegedBluetooth.markVerified() else PrivilegedBluetooth.markUnverified()
                }
                log(
                    if (confirmed) "✓ $name 连接成功（PSM 0x%04X，通道已确认）".format(Aap.PSM)
                    else "△ $name 已建链，但 2.2s 内没有任何回包，通道未确认"
                )
                return true
            } catch (t: Throwable) {
                watchdog.cancel(false)
                val c = (t as? InvocationTargetException)?.targetException ?: t
                log("✗ $name（${System.currentTimeMillis() - t0}ms）: ${c.javaClass.simpleName}: ${c.message}")
                runCatching { current?.close() }
            }
        }
        return false
    }

    /** 阻塞等待首个回包；在连接线程上调用。 */
    private fun verify(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (firstEventAt > 0L) return true
            Thread.sleep(40)
        }
        return false
    }

    private fun handshake() {
        send(Aap.HANDSHAKE)
        Thread.sleep(150)
        send(Aap.ENABLE_FEATURES)
        Thread.sleep(100)
        send(Aap.REQUEST_NOTIFICATIONS)
    }

    fun send(b: ByteArray) {
        val thisGeneration = generation
        sender.execute {
            if (thisGeneration != generation || closing) return@execute
            try {
                out?.write(b)
                out?.flush()
            } catch (t: Throwable) {
                log("发送失败: ${t.message}")
            }
        }
    }

    private fun startReader(s: BluetoothSocket, thisGeneration: Long) {
        Thread({
            val buf = ByteArray(4096)
            try {
                val inp = s.inputStream
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    for (ev in Aap.parseAll(buf.copyOf(n))) {
                        if (firstEventAt == 0L) firstEventAt = System.currentTimeMillis()
                        onEvent(ev)
                    }
                }
                if (!closing && generation == thisGeneration) onClosed("对端关闭了连接")
            } catch (t: Throwable) {
                if (!closing && generation == thisGeneration) onClosed("读取中断: ${t.message}")
            }
        }, "aap-reader").start()
    }

    fun close() {
        closing = true
        generation++
        runCatching { socket?.close() }
        socket = null
        out = null
    }

    fun diagnostics(device: BluetoothDevice): String = buildString {
        appendLine("设备：${runCatching { device.name }.getOrNull() ?: "未知"} / ${device.address}")
        appendLine("已配对：${runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)}")
        appendLine("传输：经典蓝牙 BR/EDR L2CAP，PSM 0x%04X".format(Aap.PSM))
        append(probe())
    }

    /** 列出系统里与 L2CAP 相关的隐藏接口签名，连接失败时把这段日志发回来就能针对性调整。 */
    fun probe(): String {
        unlockHiddenApi()
        return buildString {
            appendLine("== BluetoothSocket 构造器 ==")
            runCatching { BluetoothSocket::class.java.declaredConstructors.forEach { appendLine(it.toString()) } }
                .onFailure { appendLine("失败: ${it.message}") }
            appendLine("== BluetoothSocket TYPE_* ==")
            runCatching {
                BluetoothSocket::class.java.declaredFields.filter { it.name.startsWith("TYPE_") }.forEach {
                    it.isAccessible = true
                    appendLine("${it.name}=${runCatching { it.get(null) }.getOrNull()}")
                }
            }.onFailure { appendLine("失败: ${it.message}") }
            appendLine("== BluetoothDevice 中含 l2cap 的方法 ==")
            runCatching {
                BluetoothDevice::class.java.declaredMethods.filter { it.name.contains("l2cap", true) }
                    .forEach { appendLine(it.toString()) }
            }.onFailure { appendLine("失败: ${it.message}") }
            appendLine("== Shizuku ==")
            appendLine("状态：${ShizukuBridge.state().label}")
            appendLine("特权通道：${PrivilegedBluetooth.capabilityLabel()}")
            appendLine(runCatching { PrivilegedBluetooth.probe() }.getOrElse { "探测失败：${it.message}" })
        }
    }
}
