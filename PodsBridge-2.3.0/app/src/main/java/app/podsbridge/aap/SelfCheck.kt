package app.podsbridge.aap

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Constructor

/**
 * 启动自检：确认「没有 Shizuku」时那条回退路径还成立。
 *
 * 只解析构造器与隐藏方法，不发起连接——开机时不该去碰耳机。
 * 目的不是修 bug，而是让「回退路径烂掉了」这件事在启动时暴露，
 * 而不是等用户关掉 Shizuku 之后才发现连不上。
 */
object SelfCheck {

    data class Result(
        val hiddenApi: Boolean,
        val ctor6: Boolean,
        val ctor8: Boolean,
        val l2capMethod: Boolean
    ) {
        val summary: String
            get() = "HiddenApiBypass ${mark(hiddenApi)} · 6 参构造器 ${mark(ctor6)} · " +
                "8 参构造器 ${mark(ctor8)} · createL2capChannel ${mark(l2capMethod)}"

        private fun mark(b: Boolean) = if (b) "✓" else "✗"
    }

    fun run(): Result {
        val hidden = runCatching { HiddenApiBypass.addHiddenApiExemptions("L") }.isSuccess
        val ctors = runCatching { BluetoothSocket::class.java.declaredConstructors }
            .getOrDefault(emptyArray<Constructor<*>>())
        val ctor6 = ctors.any { it.parameterTypes.size == 6 }
        val ctor8 = ctors.any { it.parameterTypes.size == 8 }
        val l2cap = runCatching {
            BluetoothDevice::class.java.declaredMethods.any { it.name.contains("l2cap", true) }
        }.getOrDefault(false)
        return Result(hidden, ctor6, ctor8, l2cap)
    }
}
