package dev.xiaomipb.app.privileged

/** 从 `dumpsys usb` 输出里解析出的 Type-C 端口状态 */
data class PortState(
    val id: String,
    val connected: Boolean,
    val powerRole: String?,
    val dataRole: String?,
    val canChangeDataRole: Boolean?,
)

object UsbRoles {
    private val SAFE_ID = Regex("[A-Za-z0-9_.-]+")

    /**
     * 解析 `dumpsys usb` 的 usb_ports 部分。每个 "port={" 块里，第一次出现的
     * power_role / data_role 是当前角色，后面 role_combinations 里的是可选组合。
     */
    fun parsePorts(dump: String): List<PortState> =
        dump.split("port={").drop(1).mapNotNull { chunk ->
            val id = Regex("(?m)^\\s*id=(\\S+)").find(chunk)?.groupValues?.get(1) ?: return@mapNotNull null
            if (!SAFE_ID.matches(id)) return@mapNotNull null
            PortState(
                id = id,
                connected = Regex("(?m)^\\s*connected=(true|false)").find(chunk)?.groupValues?.get(1) == "true",
                powerRole = Regex("(?m)^\\s*power_role=(\\S+)").find(chunk)?.groupValues?.get(1),
                dataRole = Regex("(?m)^\\s*data_role=(\\S+)").find(chunk)?.groupValues?.get(1),
                canChangeDataRole = Regex("(?m)^\\s*can_change_data_role=(true|false)").find(chunk)
                    ?.groupValues?.get(1)?.toBooleanStrict(),
            )
        }

    /** 让手机当主机的命令：保持当前供电方向，只改数据角色 */
    fun hostCommand(port: PortState): String {
        val power = port.powerRole?.takeIf { it == "source" || it == "sink" } ?: "sink"
        return "dumpsys usb set-port-roles ${port.id} $power host"
    }
}
