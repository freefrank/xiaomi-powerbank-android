package dev.xiaomipb.app.usb

import dev.xiaomipb.app.protocol.BatteryId
import dev.xiaomipb.app.protocol.BatteryInfo
import dev.xiaomipb.app.protocol.CellStatus
import dev.xiaomipb.app.protocol.CellTempModel
import dev.xiaomipb.app.protocol.Decoders
import dev.xiaomipb.app.protocol.HelloInfo
import dev.xiaomipb.app.protocol.Protocol
import dev.xiaomipb.app.protocol.Qi2Status
import dev.xiaomipb.app.protocol.toHex
import java.io.Closeable
import java.io.IOException

/**
 * 充电宝命令封装。所有方法都是阻塞调用，需在后台线程执行；
 * 内部加锁，心跳和普通命令不会交错。
 */
class PowerBankClient(
    private val transport: HidTransport,
    private val log: (String) -> Unit = {},
) : Closeable {

    private val lock = Any()

    /** 丢弃 IN 端点上残留的报告，避免旧响应被当成本次命令的回复 */
    private fun drain() {
        repeat(8) {
            val stale = transport.read(15) ?: return
            log("丢弃残留 ${stale.toHex(" ")}")
        }
    }

    private fun writeFrame(frame: ByteArray) {
        log("TX ${frame.toHex(" ")}")
        transport.write(frame)
    }

    fun sendAndWait(frame: ByteArray, expectedCmd: Int?, timeoutMs: Long = 3000): Protocol.Response =
        synchronized(lock) {
            drain()
            writeFrame(frame)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) throw IOException("响应超时")
                val raw = transport.read(minOf(remaining, 3000).toInt()) ?: continue
                log("RX ${raw.toHex(" ")}")
                when (val r = Protocol.parse(raw)) {
                    is Protocol.ParseResult.Error -> log("解析错误: ${r.message}")
                    is Protocol.ParseResult.Ok -> {
                        val rsp = r.response
                        if (expectedCmd != null && rsp.cmd != expectedCmd) {
                            log("忽略非预期响应 0x%02X（期望 0x%02X）".format(rsp.cmd, expectedCmd))
                        } else {
                            if (!rsp.crcOk) log("警告: CRC 校验失败")
                            return rsp
                        }
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            throw IllegalStateException()
        }

    private fun command(cmd: Int, rsp: Int, payload: ByteArray = ByteArray(0), timeoutMs: Long = 3000) =
        sendAndWait(Protocol.commandFrame(cmd, payload), rsp, timeoutMs).payload

    fun handshake(): HelloInfo =
        Decoders.hello(sendAndWait(Protocol.helloFrame(), Protocol.RSP_HELLO).payload)

    fun batteryInfo(): BatteryInfo =
        Decoders.battery(command(Protocol.CMD_GET_BATTERY_INFO, Protocol.RSP_BATTERY_INFO))

    fun qi2Status(): Qi2Status =
        Decoders.qi2Status(command(Protocol.CMD_GET_QI2_STATUS, Protocol.RSP_QI2_STATUS))

    fun setQi2(enable: Boolean): Boolean = Decoders.qi2SetResult(
        command(Protocol.CMD_ENABLE_QI2, Protocol.RSP_ENABLE_QI2, byteArrayOf(if (enable) 1 else 0), 5000)
    )

    fun cellStatus(cellCount: Int): CellStatus {
        val payload = if (cellCount > 0) byteArrayOf(1, cellCount.toByte()) else ByteArray(0)
        return Decoders.cellStatus(command(Protocol.CMD_GET_CELL_STATUS, Protocol.RSP_CELL_STATUS, payload))
    }

    fun batteryId(cellIndex: Int): BatteryId = Decoders.batteryId(
        command(Protocol.CMD_GET_BATTERY_ID, Protocol.RSP_BATTERY_ID, byteArrayOf(cellIndex.toByte()), 1000)
    )

    fun cellTempModel(): CellTempModel =
        Decoders.cellTempModel(command(Protocol.CMD_GET_CELL_TEMP_MODEL, Protocol.RSP_CELL_TEMP_MODEL))

    /** 发送原始帧（不足 32 字节补零，超出截断），接收任意响应 */
    fun raw(bytes: ByteArray, timeoutMs: Long = 3000): Protocol.Response {
        val frame = bytes.copyOf(Protocol.FRAME_SIZE)
        return sendAndWait(frame, null, timeoutMs)
    }

    /** 心跳：发 Hello 并读走它的回复 */
    fun heartbeat() {
        sendAndWait(Protocol.helloFrame(), Protocol.RSP_HELLO, 1500)
    }

    /** 设备已拔出时只释放资源，不再发断开命令 */
    fun closeQuietly() = synchronized(lock) { transport.close() }

    override fun close() {
        synchronized(lock) {
            runCatching { writeFrame(Protocol.commandFrame(Protocol.CMD_DISCONNECT)) }
            transport.close()
        }
    }
}
