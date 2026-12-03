package platform.windows

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import platform.EqInstanceProvider
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * T-5 / AC-1, AC-2, AC-8: smoke tests for the JNA [EqInstanceProvider].
 *
 * Assumed API:
 * ```
 * class JnaEqInstanceProvider(
 *     executableName: String = InstanceDiscovery.DEFAULT_EXECUTABLE_NAME,
 * ) : platform.EqInstanceProvider
 * ```
 * using Toolhelp (`CreateToolhelp32Snapshot`/`Process32First/Next`),
 * `EnumWindows`, `GetWindowThreadProcessId`, `IsWindowVisible`,
 * `GetWindowText`, `GetForegroundWindow`, and `GetProcessTimes` via
 * `OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION)` (plan.md), feeding the
 * pure `core.InstanceDiscovery` logic.
 *
 * There is no EQ client on CI, so these use the running JVM's executable
 * name (e.g. `java.exe`) as the configured name. Windows only; skipped
 * unless `-PincludeWindowsTests`.
 */
@Tag("windows")
class JnaEqInstanceProviderTest {

    private val currentPid = ProcessHandle.current().pid().toInt()

    @Test
    fun `AC-1 finds the current process by its executable name without admin rights`() {
        val provider: EqInstanceProvider = JnaEqInstanceProvider(currentExecutableName())
        val processes = provider.findProcesses()
        assertTrue(
            processes.any { it.processId == currentPid },
            "Expected PID $currentPid among ${processes.map { it.processId }}",
        )
    }

    @Test
    fun `AC-1 matches the configured executable name case-insensitively on a real system`() {
        val processes = JnaEqInstanceProvider(currentExecutableName().uppercase()).findProcesses()
        assertTrue(processes.any { it.processId == currentPid })
    }

    @Test
    fun `AC-1 every listed process has the configured executable name`() {
        val name = currentExecutableName()
        val processes = JnaEqInstanceProvider(name).findProcesses()
        assertTrue(processes.isNotEmpty())
        assertTrue(processes.all { it.executableName.equals(name, ignoreCase = true) }, "$processes")
    }

    @Test
    fun `AC-1 an executable name nobody runs yields no processes and no instances`() {
        val provider = JnaEqInstanceProvider("no-such-process-eqbox-t5.exe")
        assertTrue(provider.findProcesses().isEmpty())
        assertTrue(provider.findInstances().isEmpty())
    }

    @Test
    fun `AC-1 default provider looks for eqgame exe and does not throw without EQ running`() {
        val processes = JnaEqInstanceProvider().findProcesses()
        assertTrue(processes.all { it.executableName.equals("eqgame.exe", ignoreCase = true) }, "$processes")
    }

    @Test
    fun `AC-2 the current process is listed with its stable start time`() {
        val processes = JnaEqInstanceProvider(currentExecutableName()).findProcesses()
        val self = processes.single { it.processId == currentPid }
        val expected = assertNotNull(JnaWindowSystem().processStartTime(currentPid))
        assertEquals(expected, self.processStartTime)
    }

    @Test
    fun `AC-2 every listed window row belongs to its process and carries its start time`() {
        val processes = JnaEqInstanceProvider(currentExecutableName()).findProcesses()
        for (p in processes) {
            for (w in p.windows) {
                assertEquals(p.processId, w.processId)
                assertEquals(p.processStartTime, w.processStartTime)
            }
        }
    }

    @Test
    fun `AC-2 at most one listed window is flagged as foreground`() {
        val windows = JnaEqInstanceProvider(currentExecutableName()).findProcesses().flatMap { it.windows }
        assertTrue(windows.count { it.foreground } <= 1, "$windows")
    }

    @Test
    fun `AC-2 findInstances has one entry per listed window`() {
        val provider = JnaEqInstanceProvider(currentExecutableName())
        val windowRows = provider.findProcesses().flatMap { it.windows }.map { it.processId to it.windowHandle }.toSet()
        val instances = provider.findInstances().map { it.processId to it.windowHandle }.toSet()
        // Windows can open/close between the two calls; only the current
        // process's rows are expected to be stable enough to compare.
        assertEquals(
            windowRows.filter { it.first == currentPid }.toSet(),
            instances.filter { it.first == currentPid }.toSet(),
        )
    }
}
