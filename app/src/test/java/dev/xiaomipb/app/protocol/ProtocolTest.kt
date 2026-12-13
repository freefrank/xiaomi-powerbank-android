package dev.xiaomipb.app.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 期望值由原 Python 实现 (xiaomi-powerbank-tools/main.py) 生成 */
class ProtocolTest {

    private fun hex(s: String) = hexToBytes(s)!!

    @Test
    fun commandFrames() {
        assertEquals(
            "A5060101DE000000000000000000000000000000000000000000000000000000",
            Protocol.commandFrame(Protocol.CMD_ENABLE_QI2, byteArrayOf(1)).toHex(),
        )
        assertEquals(
            "A501009D00000000000000000000000000000000000000000000000000000000",
            Protocol.commandFrame(Protocol.CMD_GET_BATTERY_INFO).toHex(),
        )
    }

    @Test
    fun helloFrame() {
        assertEquals(
            "A5000D806154657869616F6D692D70629A000000000000000000000000000000",
            Protocol.helloFrame(1_700_000_000L).toHex(),
        )
    }

    @Test
    fun parseRoundTrip() {
        val frame = Protocol.commandFrame(0x17, byteArrayOf(0, 1))
        val r = (Protocol.parse(frame) as Protocol.ParseResult.Ok).response
        assertEquals(0x17, r.cmd)
        assertTrue(r.crcOk)
        val q = Decoders.qi2Status(r.payload)
        assertTrue(q.success && q.enabled)
    }

    @Test
    fun parseRejectsBadHead() {
        assertTrue(Protocol.parse(hex("A4010000")) is Protocol.ParseResult.Error)
    }

    @Test
    fun batteryDecode() {
        val b = Decoders.battery(hex("00012C016400400000000021 57 E7 9A10 18FC"))
        assertEquals(true, b.statusOk)
        assertEquals("已激活", b.activate)
        assertEquals(300, b.cycleCount)
        assertEquals(100, b.health)
        assertEquals("充电", b.chargeState)
        assertEquals(2, b.cellCount)
        assertEquals(87, b.levelPct)
        assertEquals(-25, b.temperatureC)
        assertEquals(4250, b.voltageMv)
        assertEquals(-1000, b.currentMa)
    }

    @Test
    fun batteryIdDecode() {
        val p = byteArrayOf(0, 1) + "ATLNWSG3F123".toByteArray() + byteArrayOf(0)
        val id = Decoders.batteryId(p)
        assertEquals("ATLNWSG3F123", id.rawId)
        assertEquals("ATLN", id.enterpriseCode)
        assertEquals("2026-03-15", id.productionDate)
    }

    @Test
    fun cellStatusDecode() {
        // status=0; cell1: 25°C 4512mV 0mA; cell2: -127(无效) 4520mV -5mA
        val c = Decoders.cellStatus(hex("00 19 A011 0000 81 A811 FBFF"))
        assertEquals(2, c.cells.size)
        assertEquals(CellReading(1, 25, 4512, 0), c.cells[0])
        assertEquals(CellReading(2, -127, 4520, -5), c.cells[1])
    }
}
