package dev.xiaomipb.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("小米充电宝工具") },
                actions = {
                    if (s.busy) CircularProgressIndicator(Modifier.size(20.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ConnectionCard(s, vm) }
            if (s.phase == Phase.Connected) {
                s.hello?.let { h ->
                    item {
                        InfoCard("设备") {
                            Row2("名称", h.deviceName)
                            Row2("型号", "${h.deviceModel}（ID ${h.modelId}）")
                            Row2("序列号", h.serialNumber)
                            Row2("状态", h.chargingStatus)
                        }
                    }
                }
                if (s.battery != null) item { BatteryCard(s, vm) }
                s.qi2?.let { q ->
                    item {
                        InfoCard("Qi2.2 无线充电") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (q.enabled) "已开启" else "未开启", Modifier.weight(1f))
                                Switch(checked = q.enabled, enabled = !s.busy, onCheckedChange = vm::setQi2)
                            }
                        }
                    }
                }
                if (s.cells.isNotEmpty()) item { CellsCard(s) }
                if (s.cellIds.isNotEmpty()) {
                    item {
                        InfoCard("电芯编号") {
                            s.cellIds.forEach { r ->
                                if (r.id != null) {
                                    Text("#${r.index}  ${r.id.rawId.ifEmpty { "(空)" }}", fontFamily = FontFamily.Monospace)
                                    val parts = listOfNotNull(
                                        r.id.productionDate?.let { "生产日期 $it" },
                                        r.id.enterpriseCode?.let { "厂商 $it" },
                                    )
                                    if (parts.isNotEmpty()) {
                                        Text(parts.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall)
                                    }
                                } else {
                                    Text("#${r.index}  查询失败：${r.error}")
                                }
                                Spacer(Modifier.height(4.dp))
                            }
                        }
                    }
                }
                s.tempModel?.let { t ->
                    item {
                        InfoCard("电芯型号与温度阈值") {
                            Row2("电芯型号", t.batteryModel.ifEmpty { "--" })
                            Row2("温度阈值", "${t.lowTemp}°C ~ ${t.highTemp}°C")
                        }
                    }
                }
                item { RawCard(s, vm) }
            }
            item { LogCard(s, vm) }
        }
    }
}

@Composable
private fun ConnectionCard(s: UiState, vm: MainViewModel) {
    InfoCard("连接") {
        val status = when (s.phase) {
            Phase.Idle -> "未连接"
            Phase.NoDevice -> "未检测到设备"
            Phase.WaitingPermission -> "等待 USB 授权"
            Phase.Connecting -> "连接中…"
            Phase.Connected -> "已连接"
            Phase.Error -> "出错"
        }
        Text(status, fontWeight = FontWeight.SemiBold)
        s.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (s.phase != Phase.Connected) {
            Text(
                "使用方法：连续按 8 次充电宝按钮进入数据传输模式，再用 USB 线（OTG）接到手机。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "插上后没反应：充电宝把手机当成了被充电的一方。点“一键切主机”（需要 Shizuku 或 root），" +
                    "或点“打开 USB 设置”把“USB 控制方”改成“本设备”。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        s.transportInfo?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.phase == Phase.Connected) {
                Button(onClick = vm::refreshAll, enabled = !s.busy) { Text("刷新") }
                OutlinedButton(onClick = vm::disconnect) { Text("断开") }
            } else {
                Button(onClick = vm::scan, enabled = s.phase != Phase.Connecting) { Text("连接") }
                OutlinedButton(onClick = vm::switchToHost, enabled = !s.hostBusy) { Text("一键切主机") }
            }
        }
        if (s.phase != Phase.Connected) {
            val ctx = LocalContext.current
            TextButton(onClick = { openUsbSettings(ctx) }) { Text("打开 USB 设置") }
            s.hostMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun BatteryCard(s: UiState, vm: MainViewModel) {
    val b = s.battery ?: return
    InfoCard("电池") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${b.levelPct}%", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            Text("实时", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.width(6.dp))
            Switch(checked = s.liveRefresh, onCheckedChange = vm::setLiveRefresh)
        }
        LinearProgressIndicator(progress = { b.levelPct.coerceIn(0, 100) / 100f }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row2("充放电", b.chargeState)
        Row2("电压", "${b.voltageMv} mV")
        Row2("电流", "${b.currentMa} mA")
        Row2("功率", "%.2f W".format(b.voltageMv * b.currentMa / 1_000_000.0))
        Row2("温度", "${b.temperatureC} °C")
        Row2("循环次数", "${b.cycleCount}")
        Row2("健康度", "${b.health}")
        Row2("激活", b.activate)
        Row2("电芯配置", "${b.cellCount} 节")
        if (b.faultType != 0 || b.errorValue != 0 || b.historyErrors != 0) {
            Row2("故障", "类型 ${b.faultType} · 错误值 ${b.errorValue} · 历史 ${b.historyErrors}")
        }
        if (!b.statusOk) Row2("状态码", "失败(${b.statusCode})")
    }
}

@Composable
private fun CellsCard(s: UiState) {
    InfoCard("电芯状态") {
        s.cells.forEach { c ->
            val temp = if (c.tempC == -127) "--" else "${c.tempC}°C"
            Row2("#${c.index}", "${c.voltageMv} mV   ${c.currentMa} mA   $temp")
        }
    }
}

@Composable
private fun RawCard(s: UiState, vm: MainViewModel) {
    var hex by rememberSaveable { mutableStateOf("") }
    InfoCard("原始命令") {
        OutlinedTextField(
            value = hex,
            onValueChange = { hex = it },
            label = { Text("十六进制，如 A5070000…") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "不会自动计算 CRC；不足 32 字节补零。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { vm.sendRaw(hex) }, enabled = !s.busy && hex.isNotBlank()) { Text("发送") }
        s.rawResult?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LogCard(s: UiState, vm: MainViewModel) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    InfoCard("通信日志（${s.log.size}）") {
        Row {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起" else "展开") }
            TextButton(onClick = vm::clearLog) { Text("清空") }
        }
        if (expanded) {
            HorizontalDivider()
            s.log.takeLast(120).forEach {
                Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun Row2(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, Modifier.width(88.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

/** 打开系统 USB 偏好设置（"USB 控制方"在这里）；打不开时退到开发者选项，再退到设置首页 */
private fun openUsbSettings(ctx: Context) {
    val candidates = listOf(
        Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.Settings\$UsbDetailsActivity")),
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )
    for (intent in candidates) {
        val ok = runCatching {
            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (ok) return
    }
}
