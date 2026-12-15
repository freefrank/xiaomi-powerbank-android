package dev.xiaomipb.app.protocol

/**
 * 小米充电宝 USB HID 通信协议。
 *
 * 移植自 https://github.com/yomiel-s/xiaomi-powerbank-tools (MIT)，
 * 帧格式: HEAD(0xA5) + CMD + LEN + payload + CRC8，填充到 32 字节；CRC-8 多项式 0x07。
 */
object Protocol {
    val VENDOR_IDS = intArrayOf(0x2717, 0x1A86)
    const val FRAME_SIZE = 32
    const val HEAD = 0xA5

    // 发送命令
    const val CMD_HELLO = 0x00
    const val CMD_GET_BATTERY_INFO = 0x01
    const val CMD_GET_CELL_STATUS = 0x02
    const val CMD_GET_HISTORY = 0x03
    const val CMD_GET_BATTERY_ID = 0x04
    const val CMD_DISCONNECT = 0x05
    const val CMD_ENABLE_QI2 = 0x06
    const val CMD_GET_QI2_STATUS = 0x07
    const val CMD_GET_CELL_TEMP_MODEL = 0x08

    // 响应命令
    const val RSP_HELLO = 0x10
    const val RSP_BATTERY_INFO = 0x11
    const val RSP_CELL_STATUS = 0x12
    const val RSP_HISTORY = 0x13
    const val RSP_BATTERY_ID = 0x14
    const val RSP_ENABLE_QI2 = 0x16
    const val RSP_QI2_STATUS = 0x17
    const val RSP_CELL_TEMP_MODEL = 0x18

    data class Model(val id: Int, val name: String, val code: String)

    val MODELS = listOf(
        Model(1, "小米自带线充电宝 10000 67W", "PB1067MI"),
        Model(2, "小米自带线充电宝 10000 口袋版", "P15"),
        Model(3, "小米充电宝 自带线 快充版 20000 45W", "PB2045MI"),
        Model(4, "小米自带线充电宝 20000 22.5W", "PB2020"),
        Model(5, "小米自带线充电宝 20000 67W", "PB2067MI"),
        Model(6, "小米充电宝 Pro 25000 250W", "P25"),
        Model(7, "小米充电宝 伸缩线 10000 55W", "NPB1055R"),
        Model(8, "小米充电宝 三合一 10000 67W", "AC1067"),
        Model(9, "小米金沙江充电宝 超薄磁吸 10000 45W", "WPB1025S"),
        Model(10, "小米金沙江充电宝 超薄磁吸 5000 27W", "WPB0525S"),
        Model(11, "小米充电宝 磁吸支架 10000 7.5W 2026版", "WPB1007ZX"),
        Model(12, "小米充电宝 磁吸自带线 10000 45W", "WPB1025"),
        Model(13, "小米自带线充电宝 10000 口袋版 2026", "P15"),
        Model(14, "小米自带线充电宝 20000 22.5W 2026", "PB2020"),
        Model(16, "小米金沙江充电宝 10000", "WPB1026S"),
    )

    fun crc8(data: ByteArray, length: Int = data.size): Int {
        var t = 0
        for (i in 0 until length) {
            t = t xor (data[i].toInt() and 0xFF)
            repeat(8) {
                t = if (t and 0x80 != 0) (t shl 1) xor 0x07 else t shl 1
                t = t and 0xFF
            }
        }
        return t
    }

    /** HEAD + CMD + LEN + payload + CRC8，填充到 32 字节 */
    fun commandFrame(cmd: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        require(payload.size <= FRAME_SIZE - 4) { "payload 过长" }
        val frame = ByteArray(FRAME_SIZE)
        frame[0] = HEAD.toByte()
        frame[1] = cmd.toByte()
        frame[2] = payload.size.toByte()
        payload.copyInto(frame, 3)
        val n = 3 + payload.size
        frame[n] = crc8(frame, n).toByte()
        return frame
    }

    /** Hello 握手帧：A5 00 0D <4字节小端时间戳(UTC+8)> "xiaomi-pb" <CRC8> */
    fun helloFrame(epochSeconds: Long = System.currentTimeMillis() / 1000): ByteArray {
        val frame = ByteArray(FRAME_SIZE)
        frame[0] = HEAD.toByte()
        frame[1] = CMD_HELLO.toByte()
        frame[2] = 13
        val ts = epochSeconds + 28800
        for (i in 0 until 4) frame[3 + i] = (ts shr (8 * i)).toByte()
        val magic = "xiaomi-pb".toByteArray(Charsets.US_ASCII)
        magic.copyInto(frame, 7)
        frame[16] = crc8(frame, 16).toByte()
        return frame
    }

    data class Response(
        val cmd: Int,
        val payload: ByteArray,
        val payloadLen: Int,
        val crcOk: Boolean,
    )

    sealed class ParseResult {
        data class Ok(val response: Response) : ParseResult()
        data class Error(val message: String) : ParseResult()
    }

    fun parse(data: ByteArray): ParseResult {
        if (data.size < 4) return ParseResult.Error("数据长度不足")
        val head = data[0].u8
        if (head != HEAD) return ParseResult.Error("帧头错误: 期望 0xA5, 实际 0x%02X".format(head))
        val cmd = data[1].u8
        val payloadLen = data[2].u8
        val actual = minOf(payloadLen, data.size - 4)
        val payload = data.copyOfRange(3, 3 + actual)
        val received = data[3 + actual].u8
        val crcInput = byteArrayOf(HEAD.toByte(), cmd.toByte(), payloadLen.toByte()) + payload
        return ParseResult.Ok(Response(cmd, payload, payloadLen, received == crc8(crcInput)))
    }
}

internal val Byte.u8: Int get() = toInt() and 0xFF
internal fun ByteArray.u16le(off: Int): Int = this[off].u8 or (this[off + 1].u8 shl 8)
internal fun ByteArray.s16le(off: Int): Int = u16le(off).let { if (it > 32767) it - 65536 else it }
internal fun Byte.s8(): Int = toInt()

fun ByteArray.toHex(sep: String = ""): String = joinToString(sep) { "%02X".format(it.u8) }

fun hexToBytes(input: String): ByteArray? {
    val s = input.replace(" ", "").replace("0x", "").replace("0X", "")
    if (s.isEmpty() || s.length % 2 != 0) return null
    return try {
        ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    } catch (_: NumberFormatException) {
        null
    }
}
