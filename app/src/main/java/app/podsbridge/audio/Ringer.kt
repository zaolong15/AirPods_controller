package app.podsbridge.audio

import android.media.AudioManager
import android.media.ToneGenerator
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * 响铃定位：AACP 没有「让充电盒响」的公开控制项，Android 也拿不到 UWB，
 * 所以退化为「用最大媒体音量在耳机上播一段提示音」——耳机戴着或落在附近时一样能找到。
 * 这不是 Apple 的播放声音，命名与文案上都按实际能力写。
 */
object Ringer {
    private var tone: ToneGenerator? = null
    private var timer: ScheduledExecutorService? = null

    @Volatile var ringing: Boolean = false
        private set

    fun start(seconds: Int = 12) {
        stop()
        val tg = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 100) }.getOrNull() ?: return
        tone = tg
        ringing = true
        val exec = Executors.newSingleThreadScheduledExecutor()
        timer = exec
        exec.scheduleAtFixedRate({
            runCatching { tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 700) }
        }, 0, 900, TimeUnit.MILLISECONDS)
        exec.schedule({ stop() }, seconds.toLong(), TimeUnit.SECONDS)
    }

    fun stop() {
        ringing = false
        timer?.shutdownNow()
        timer = null
        runCatching { tone?.stopTone() }
        runCatching { tone?.release() }
        tone = null
    }
}
