package dev.xiaomipb.app.protocol

/** 各响应的解码，字段含义与原 Python 工具一致。 */

data class HelloInfo(
    val modelId: Int,
    val deviceName: String,
    val deviceModel: String,
    val serialNumber: String,
    val chargingStatus: String,
)

data class BatteryInfo(
    val statusOk: Boolean,
    val statusCode: Int,
    val activate: String,
    val cycleCount: Int,
    val health: Int,
    val chargeState: String,
    val faultType: Int,
    val errorValue: Int,
    val historyErrors: Int,
    val cellCount: Int,
    val levelPct: Int,
    val temperatureC: Int,
    val voltageMv: Int,
    val currentMa: Int,
)

data class Qi2Status(val success: Boolean, val enabled: Boolean)

data class CellReading(val index: Int, val tempC: Int, val voltageMv: Int, val currentMa: Int)

data class CellStatus(val statusOk: Boolean, val statusCode: Int, val cells: List<CellReading>)

data class BatteryId(
    val statusOk: Boolean,
    val cellIndex: Int,
    val rawId: String,
    val enterpriseCode: String?,
    val productionDate: String?,
)

data class CellTempModel(val success: Boolean, val highTemp: Int, val lowTemp: Int, val batteryModel: String)

class DecodeException(message: String) : Exception(message)

object Decoders {
    private fun need(payload: ByteArray, n: Int, what: String) {
        if (payload.size < n) throw DecodeException("$what 数据不足 ${payload.size}/$n")
    }

    private fun asciiZ(bytes: ByteArray): String {
        val end = bytes.indexOf(0).let { if (it < 0) bytes.size else it }
        return String(bytes, 0, end, Charsets.US_ASCII)
    }

    fun hello(p: ByteArray): HelloInfo {
        need(p, 23, "Hello 响应")
        val modelId = p.u16le(0)
        val sn = asciiZ(p.copyOfRange(2, 22))
        val status = when (val c = p[22].u8) {
            0 -> "空闲"; 1 -> "充电中"; 2 -> "放电中"; else -> "未知($c)"
        }
        val model = Protocol.MODELS.firstOrNull { it.id == modelId }
        return HelloInfo(modelId, model?.name ?: "未知型号", model?.code ?: "--", sn, status)
    }

    fun battery(p: ByteArray): BatteryInfo {
        need(p, 18, "电池")
        val status = p[0].u8
        val activate = when (val a = p[1].u8) { 1 -> "已激活"; 0 -> "未激活"; else -> "保留($a)" }
        val chargeErr = p[6].u8
        val chg = (chargeErr shr 6) and 3
        val cellConfig = p[11].u8
        val series = (cellConfig shr 4) and 0x0F
        val parallel = cellConfig and 0x0F
        val s = if (series == 0 && cellConfig != 0) 1 else series
        val pa = if (parallel == 0 && cellConfig != 0) 1 else parallel
        return BatteryInfo(
            statusOk = status == 0,
            statusCode = status,
            activate = activate,
            cycleCount = p.u16le(2),
            health = p.u16le(4),
            chargeState = when (chg) { 0 -> "放电"; 1 -> "充电"; 2 -> "空闲"; else -> "未知($chg)" },
            faultType = chargeErr and 0x3F,
            errorValue = p.u16le(7),
            historyErrors = p.u16le(9),
            cellCount = s * pa,
            levelPct = p[12].u8,
            temperatureC = p[13].s8(),
            voltageMv = p.u16le(14),
            currentMa = p.s16le(16),
        )
    }

    fun qi2Status(p: ByteArray): Qi2Status {
        need(p, 2, "Qi2 状态")
        return Qi2Status(success = p[0].u8 == 0, enabled = p[1].u8 == 1)
    }

    /** Qi2 设置响应：true 表示设置成功 */
    fun qi2SetResult(p: ByteArray): Boolean {
        need(p, 1, "Qi2 设置响应")
        return p[0].u8 == 0
    }

    fun cellStatus(p: ByteArray): CellStatus {
        need(p, 1, "电芯")
        val status = p[0].u8
        if (status != 0) return CellStatus(false, status, emptyList())
        val cells = (0 until (p.size - 1) / 5).map { i ->
            val o = 1 + i * 5
            CellReading(i + 1, p[o].s8(), p.u16le(o + 1), p.s16le(o + 3))
        }
        return CellStatus(true, 0, cells)
    }

    private val YEAR = mapOf(
        'F' to 2025, 'G' to 2026, 'H' to 2027, 'J' to 2028, 'K' to 2029, 'L' to 2030, 'M' to 2031,
        'N' to 2032, 'P' to 2033, 'R' to 2034, 'S' to 2035, 'T' to 2036, 'V' to 2037,
    )
    private val MONTH = "123456789ABC".withIndex().associate { (i, c) -> c to i + 1 }
    private val DAY = "123456789ABCDEFGHJKLMNPRSTVWXY".withIndex().associate { (i, c) -> c to i + 1 } + ('0' to 31)

    fun batteryId(p: ByteArray): BatteryId {
        need(p, 2, "电池编号")
        val raw = if (p.size > 2) asciiZ(p.copyOfRange(2, p.size)) else ""
        val s = raw.replace(" ", "")
        var enterprise: String? = null
        var date: String? = null
        if (s.length >= 9) {
            enterprise = s.substring(0, 4)
            val y = YEAR[s[6]]
            val m = MONTH[s[7]]
            val d = DAY[s[8]]
            date = if (y != null && m != null && d != null) {
                "%d-%02d-%02d".format(y, m, d)
            } else {
                "${y ?: "未知(${s[6]})"}-${m ?: "未知(${s[7]})"}-${d ?: "未知(${s[8]})"}"
            }
        }
        return BatteryId(p[0].u8 == 0, p[1].u8, raw, enterprise, date)
    }

    fun cellTempModel(p: ByteArray): CellTempModel {
        need(p, 5, "温度阈值")
        return CellTempModel(
            success = p[0].u8 == 0,
            highTemp = p.s16le(1),
            lowTemp = p.s16le(3),
            batteryModel = asciiZ(p.copyOfRange(5, p.size)),
        )
    }
}
