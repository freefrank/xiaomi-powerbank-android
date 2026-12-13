package dev.xiaomipb.app.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import java.io.Closeable
import java.io.IOException

/**
 * 通过 Android USB Host API 直接读写 HID 接口（无 report ID）。
 * 有中断 OUT 端点就走端点，没有就用 SET_REPORT 控制传输。
 */
class HidTransport private constructor(
    private val connection: UsbDeviceConnection,
    private val iface: UsbInterface,
    private val inEp: UsbEndpoint,
    private val outEp: UsbEndpoint?,
) : Closeable {

    val describe: String =
        "接口 #${iface.id}, IN 0x%02X(%d), OUT %s".format(
            inEp.address, inEp.maxPacketSize,
            outEp?.let { "0x%02X(%d)".format(it.address, it.maxPacketSize) } ?: "无（SET_REPORT）",
        )

    fun write(data: ByteArray, timeoutMs: Int = 1000) {
        val n = if (outEp != null) {
            connection.bulkTransfer(outEp, data, data.size, timeoutMs)
        } else {
            // bmRequestType: Host→Device | Class | Interface; bRequest: SET_REPORT; wValue: Output report, ID 0
            connection.controlTransfer(0x21, 0x09, 0x0200, iface.id, data, data.size, timeoutMs)
        }
        if (n < 0) throw IOException("USB 写入失败")
    }

    /** 读取一个输入报告；超时返回 null */
    fun read(timeoutMs: Int): ByteArray? {
        val buf = ByteArray(maxOf(inEp.maxPacketSize, 64))
        val n = connection.bulkTransfer(inEp, buf, buf.size, timeoutMs)
        return if (n > 0) buf.copyOf(n) else null
    }

    override fun close() {
        runCatching { connection.releaseInterface(iface) }
        runCatching { connection.close() }
    }

    companion object {
        fun open(manager: UsbManager, device: UsbDevice): HidTransport {
            val iface = (0 until device.interfaceCount).map { device.getInterface(it) }
                .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_HID }
                ?: throw IOException("设备没有 HID 接口")
            var inEp: UsbEndpoint? = null
            var outEp: UsbEndpoint? = null
            for (i in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(i)
                if (ep.type != UsbConstants.USB_ENDPOINT_XFER_INT) continue
                if (ep.direction == UsbConstants.USB_DIR_IN && inEp == null) inEp = ep
                if (ep.direction == UsbConstants.USB_DIR_OUT && outEp == null) outEp = ep
            }
            if (inEp == null) throw IOException("HID 接口没有中断 IN 端点")
            val conn = manager.openDevice(device) ?: throw IOException("无法打开设备（没有 USB 权限？）")
            if (!conn.claimInterface(iface, true)) {
                conn.close()
                throw IOException("无法占用 HID 接口")
            }
            return HidTransport(conn, iface, inEp, outEp)
        }
    }
}
