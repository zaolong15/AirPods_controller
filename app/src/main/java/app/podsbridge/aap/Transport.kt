package app.podsbridge.aap

/**
 * 当前 AACP 数据通道。
 *
 * 之前只有「连上/没连上」两种状态，用户看不出这一条是 Shizuku 特权通道建起来的、
 * 还是反射构造器建起来的，也不知道通道是否真的通过话。把它变成一等状态，
 * 通知、诊断页、日志都显示它，降级才看得见。
 */
enum class Transport(val label: String) {
    NONE("未连接"),
    SHIZUKU("Shizuku"),
    REFLECTION("反射"),
    BLE("BLE")
}
