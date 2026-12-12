package app.podsbridge.shizuku

import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.util.concurrent.TimeUnit

/**
 * Shizuku 通道。
 *
 * 提供两类能力：
 *  1) 以 shell 身份执行命令（pm grant / appops / deviceidle），用于静默授权与待命模式加固；
 *  2) 把系统服务的 Binder 包一层，让调用以 shell uid 进入系统进程，
 *     从而越过 BLUETOOTH_PRIVILEGED 这类签名权限检查（见 PrivilegedBluetooth）。
 *
 * 状态不缓存：Shizuku 随时可能被系统杀掉或用户撤销，每次连接前都要重新问一次。
 */
object ShizukuBridge {

    enum class State(val label: String) {
        NO_SERVICE("未安装或未运行"),
        NOT_GRANTED("已连接，未授权"),
        READY("已授权")
    }

    fun state(): State = try {
        when {
            !Shizuku.pingBinder() -> State.NO_SERVICE
            Shizuku.isPreV11() -> State.READY
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> State.READY
            else -> State.NOT_GRANTED
        }
    } catch (t: Throwable) {
        State.NO_SERVICE
    }

    fun isReady(): Boolean = state() == State.READY

    fun requestPermission(requestCode: Int, onResult: (Boolean) -> Unit) {
        if (state() == State.READY) { onResult(true); return }
        if (state() == State.NO_SERVICE) { onResult(false); return }
        val listener = Shizuku.OnRequestPermissionResultListener { code, grant ->
            if (code == requestCode) onResult(grant == PackageManager.PERMISSION_GRANTED)
        }
        runCatching {
            Shizuku.addRequestPermissionResultListener(listener)
            Shizuku.requestPermission(requestCode)
        }.onFailure { onResult(false) }
    }

        /**
     * 阻塞执行一条 shell 命令，返回 stdout+stderr 合并结果。
     * Shizuku 13.1.5 把 newProcess 收成了 private，只能反射调用；
     * 反射失败时返回 ERR 字符串，调用方按「授权失败」处理即可，不会崩。
     */
    fun exec(cmd: String): String = try {
        val cls = Class.forName("rikka.shizuku.Shizuku")
        val m = cls.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        val out = p.inputStream.bufferedReader().use { it.readText() }
        p.waitFor(8, TimeUnit.SECONDS)
        out.trim()
    } catch (t: Throwable) {
        "ERR ${t.javaClass.simpleName}: ${t.message}"
    }


    /** 逐条静默授予运行时权限，返回授予失败的权限列表。 */
    fun grantRuntime(pkg: String, perms: List<String>): List<String> {
        val failed = ArrayList<String>()
        for (perm in perms) {
            val out = exec("pm grant $pkg $perm 2>&1")
            if (out.contains("Error", true) || out.contains("Exception", true) ||
                out.contains("not a changeable", true)
            ) failed.add(perm)
        }
        return failed
    }

    /** 待命模式在国产 ROM 上被清理，用 doze 白名单 + 后台 appops 兜一层。 */
    fun hardenStandby(pkg: String): String = buildString {
        appendLine(exec("dumpsys deviceidle whitelist +$pkg 2>&1"))
        appendLine(exec("cmd appops set $pkg RUN_IN_BACKGROUND allow 2>&1"))
        appendLine(exec("cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow 2>&1"))
    }.trim()

    /** 拿到被 Shizuku 代理的系统服务 Binder；调用方以 shell uid 进入系统进程。 */
    fun serviceBinder(name: String): IBinder? =
        runCatching { ShizukuBinderWrapper(SystemServiceHelper.getSystemService(name)) }.getOrNull()

    /**
     * 监听 Shizuku 进程生死。它随时可能被系统杀掉，若界面不跟着变，
     * 用户会一直以为「已授权」，直到连接失败才发现特权通道早就没了。
     */
    fun watch(onAlive: () -> Unit, onDead: () -> Unit) {
        runCatching { Shizuku.addBinderReceivedListener { onAlive() } }
        runCatching { Shizuku.addBinderDeadListener { onDead() } }
    }
}
