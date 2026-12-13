package dev.xiaomipb.app.ui

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.xiaomipb.app.protocol.BatteryId
import dev.xiaomipb.app.protocol.BatteryInfo
import dev.xiaomipb.app.protocol.CellReading
import dev.xiaomipb.app.protocol.CellTempModel
import dev.xiaomipb.app.protocol.HelloInfo
import dev.xiaomipb.app.protocol.Protocol
import dev.xiaomipb.app.protocol.Qi2Status
import dev.xiaomipb.app.protocol.hexToBytes
import dev.xiaomipb.app.protocol.toHex
import dev.xiaomipb.app.usb.HidTransport
import dev.xiaomipb.app.usb.PowerBankClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

enum class Phase { Idle, NoDevice, WaitingPermission, Connecting, Connected, Error }

data class CellIdRow(val index: Int, val id: BatteryId?, val error: String?)

data class UiState(
    val phase: Phase = Phase.Idle,
    val message: String? = null,
    val transportInfo: String? = null,
    val hello: HelloInfo? = null,
    val battery: BatteryInfo? = null,
    val qi2: Qi2Status? = null,
    val cells: List<CellReading> = emptyList(),
    val cellIds: List<CellIdRow> = emptyList(),
    val tempModel: CellTempModel? = null,
    val busy: Boolean = false,
    val liveRefresh: Boolean = false,
    val rawResult: String? = null,
    val log: List<String> = emptyList(),
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var client: PowerBankClient? = null
    private var device: UsbDevice? = null
    private var heartbeatJob: Job? = null
    private var liveJob: Job? = null

    private val permissionAction = "${app.packageName}.USB_PERMISSION"
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val dev = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            when (intent.action) {
                permissionAction -> {
                    if (dev == null) return
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                        connect(dev)
                    } else {
                        _state.update { it.copy(phase = Phase.Error, message = "USB 权限被拒绝") }
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (dev != null && dev.deviceName == device?.deviceName) {
                        appendLog("设备已拔出")
                        closeClient(sendDisconnect = false)
                        _state.update { UiState(phase = Phase.Idle, message = "设备已断开", log = it.log) }
                    }
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(permissionAction)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun appendLog(line: String) {
        val stamped = "${timeFmt.format(Date())}  $line"
        _state.update { it.copy(log = (it.log + stamped).takeLast(300)) }
    }

    private fun isPowerBank(d: UsbDevice) = Protocol.VENDOR_IDS.contains(d.vendorId) &&
        (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_HID }

    /** 扫描已接入的设备并连接 */
    fun scan() {
        if (client != null) return
        val dev = usb.deviceList.values.firstOrNull(::isPowerBank)
        if (dev == null) {
            _state.update {
                it.copy(phase = Phase.NoDevice, message = "没有检测到充电宝。连续按 8 次充电宝按钮进入数据传输模式，再用 OTG 接到手机。")
            }
            return
        }
        requestOrConnect(dev)
    }

    /** 由 USB_DEVICE_ATTACHED 启动时调用 */
    fun onDeviceAttached(dev: UsbDevice) {
        if (client != null || !isPowerBank(dev)) return
        requestOrConnect(dev)
    }

    private fun requestOrConnect(dev: UsbDevice) {
        if (usb.hasPermission(dev)) {
            connect(dev)
            return
        }
        _state.update { it.copy(phase = Phase.WaitingPermission, message = "请在弹窗中允许访问 USB 设备") }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        val intent = Intent(permissionAction).setPackage(getApplication<Application>().packageName)
        usb.requestPermission(dev, PendingIntent.getBroadcast(getApplication(), 0, intent, flags))
    }

    private fun connect(dev: UsbDevice) {
        if (client != null) return
        viewModelScope.launch {
            _state.update { it.copy(phase = Phase.Connecting, message = "正在连接…", busy = true) }
            appendLog("打开 %s VID=0x%04X PID=0x%04X".format(dev.productName ?: "?", dev.vendorId, dev.productId))
            val result = withContext(io) {
                runCatching {
                    val transport = HidTransport.open(usb, dev)
                    appendLog(transport.describe)
                    _state.update { it.copy(transportInfo = transport.describe) }
                    val c = PowerBankClient(transport, ::appendLog)
                    try {
                        c to c.handshake()
                    } catch (e: Exception) {
                        c.close()
                        throw e
                    }
                }
            }
            result.onSuccess { (c, hello) ->
                client = c
                device = dev
                _state.update {
                    it.copy(phase = Phase.Connected, message = null, hello = hello, busy = false)
                }
                startHeartbeat()
                refreshAll()
            }.onFailure { e ->
                _state.update { it.copy(phase = Phase.Error, message = "连接失败: ${e.message}", busy = false) }
            }
        }
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = viewModelScope.launch {
            while (isActive) {
                delay(15_000)
                val c = client ?: break
                // 实时刷新开着时命令本身就能保活
                if (_state.value.liveRefresh || _state.value.busy) continue
                withContext(io) { runCatching { c.heartbeat() } }
                    .onFailure { appendLog("心跳失败: ${it.message}") }
            }
        }
    }

    private inline fun runOp(crossinline block: (PowerBankClient) -> Unit) {
        val c = client ?: return
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val r = withContext(io) { runCatching { block(c) } }
            r.onFailure { e ->
                appendLog("错误: ${e.message}")
                _state.update { it.copy(message = "操作失败: ${e.message}") }
            }
            _state.update { it.copy(busy = false) }
        }
    }

    fun refreshAll() = runOp { c ->
        val battery = c.batteryInfo()
        _state.update { it.copy(battery = battery, message = null) }
        runCatching { c.qi2Status() }.onSuccess { q -> _state.update { it.copy(qi2 = q) } }
        val count = battery.cellCount
        runCatching { c.cellStatus(count) }.onSuccess { cs -> _state.update { it.copy(cells = cs.cells) } }
        val ids = (1..count).map { i ->
            runCatching { c.batteryId(i) }.fold(
                onSuccess = { CellIdRow(i, it, null) },
                onFailure = { CellIdRow(i, null, it.message) },
            )
        }
        _state.update { it.copy(cellIds = ids) }
        runCatching { c.cellTempModel() }.onSuccess { t -> _state.update { it.copy(tempModel = t) } }
    }

    private fun refreshLive() = runOp { c ->
        val battery = c.batteryInfo()
        val cells = runCatching { c.cellStatus(battery.cellCount).cells }.getOrNull()
        _state.update { it.copy(battery = battery, cells = cells ?: it.cells) }
    }

    fun setLiveRefresh(on: Boolean) {
        _state.update { it.copy(liveRefresh = on) }
        liveJob?.cancel()
        if (on) {
            liveJob = viewModelScope.launch {
                while (isActive && client != null) {
                    refreshLive()
                    delay(2_000)
                }
            }
        }
    }

    fun setQi2(enable: Boolean) = runOp { c ->
        val ok = c.setQi2(enable)
        appendLog("Qi2.2 ${if (enable) "开启" else "关闭"}${if (ok) "成功" else "失败"}")
        val q = c.qi2Status()
        _state.update {
            it.copy(qi2 = q, message = if (ok) null else "Qi2.2 设置失败")
        }
    }

    fun sendRaw(hex: String) {
        val bytes = hexToBytes(hex)
        if (bytes == null) {
            _state.update { it.copy(rawResult = "无效的十六进制字符串") }
            return
        }
        runOp { c ->
            val r = c.raw(bytes)
            val text = "命令: 0x%02X\n负载: %s\nCRC: %s".format(
                r.cmd, r.payload.toHex(" ").ifEmpty { "(空)" }, if (r.crcOk) "通过" else "失败",
            )
            _state.update { it.copy(rawResult = text) }
        }
    }

    fun clearLog() = _state.update { it.copy(log = emptyList()) }

    fun disconnect() {
        closeClient(sendDisconnect = true)
        _state.update { UiState(phase = Phase.Idle, message = "已断开", log = it.log) }
    }

    private fun closeClient(sendDisconnect: Boolean) {
        heartbeatJob?.cancel()
        liveJob?.cancel()
        val c = client ?: return
        client = null
        device = null
        viewModelScope.launch(io) {
            if (sendDisconnect) runCatching { c.close() } else runCatching { c.closeQuietly() }
        }
    }

    override fun onCleared() {
        runCatching { getApplication<Application>().unregisterReceiver(receiver) }
        heartbeatJob?.cancel()
        liveJob?.cancel()
        client?.let { c -> io.executor.execute { runCatching { c.close() } } }
        client = null
        io.executor.execute { io.close() }
    }
}
