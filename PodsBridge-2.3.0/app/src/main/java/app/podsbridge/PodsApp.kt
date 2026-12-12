package app.podsbridge

import android.app.Application
import app.podsbridge.aap.SelfCheck
import app.podsbridge.aap.Transport
import app.podsbridge.audio.Effects
import app.podsbridge.shizuku.ShizukuBridge

class PodsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        PodsStore.load()
        Effects.load()
        Gestures.load()

        // Shizuku 的 binder 会在任意时刻到达或消失，状态必须跟着变，不能只在启动时算一次。
        ShizukuBridge.watch(
            onAlive = { PodsStore.update { it.copy(shizuku = ShizukuBridge.state().label) } },
            onDead = {
                PodsStore.update {
                    it.copy(
                        shizuku = ShizukuBridge.State.NO_SERVICE.label,
                        // 正在用特权通道跑着的会话，从这一刻起是降级运行，必须让用户看见。
                        transportDegraded = it.connected && it.transport == Transport.SHIZUKU
                    )
                }
                PodsStore.log("Shizuku 服务已断开，特权通道失效；已连接会话降级运行")
            }
        )

        // 启动自检：确认关掉 Shizuku 之后那条回退路径仍然成立。
        Thread {
            val r = SelfCheck.run()
            PodsStore.log("启动自检：${r.summary}")
            if (!r.ctor6 && !r.ctor8) PodsStore.log("⚠ 反射构造器全部缺失，无 Shizuku 时将无法建链")
        }.apply { isDaemon = true }.start()
    }
}
