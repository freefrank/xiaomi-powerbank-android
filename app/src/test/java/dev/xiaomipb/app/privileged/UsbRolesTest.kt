package dev.xiaomipb.app.privileged

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbRolesTest {

    // 节选自 OPPO PLP110（Android 16）插着充电宝时的 dumpsys usb
    private val dump = """
        USB MANAGER STATE (dumpsys usb):
          device_manager={
            handler={
              current_functions_str=adb
              connected=false
              host_connected=false
            }
          }
          host_manager={
            num_connects=0
          }
          port_manager={
            usb_ports={
              port={
                id=port0
                supported_modes=dual, audio_acc
                supports_compliance_warnings=false
                connected=true
                current_mode=ufp
                power_role=sink
                data_role=device
                role_combinations=[
                    power_role=source
                    data_role=host
                    power_role=sink
                    data_role=host
                ]
                contaminant_presence_status=not detected
              can_change_mode=true
              can_change_power_role=true
              can_change_data_role=true
              connected_at_millis=7304809
    """.trimIndent()

    @Test
    fun parsesCurrentRolesNotCombinations() {
        val ports = UsbRoles.parsePorts(dump)
        assertEquals(1, ports.size)
        val p = ports[0]
        assertEquals("port0", p.id)
        assertTrue(p.connected)
        assertEquals("sink", p.powerRole)
        assertEquals("device", p.dataRole)
        assertEquals(true, p.canChangeDataRole)
    }

    @Test
    fun hostCommandKeepsPowerRole() {
        val p = UsbRoles.parsePorts(dump)[0]
        assertEquals("dumpsys usb set-port-roles port0 sink host", UsbRoles.hostCommand(p))
        val src = p.copy(powerRole = "source")
        assertEquals("dumpsys usb set-port-roles port0 source host", UsbRoles.hostCommand(src))
        val none = p.copy(powerRole = "no-power")
        assertEquals("dumpsys usb set-port-roles port0 sink host", UsbRoles.hostCommand(none))
    }

    @Test
    fun disconnectedAndUnsafeIds() {
        val off = dump.replace("connected=true", "connected=false")
        assertEquals(false, UsbRoles.parsePorts(off)[0].connected)
        val evil = dump.replace("id=port0", "id=port0;reboot")
        assertTrue(UsbRoles.parsePorts(evil).isEmpty())
    }
}
