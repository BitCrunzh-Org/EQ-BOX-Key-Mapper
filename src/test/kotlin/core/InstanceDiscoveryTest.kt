package core

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * T-5 / AC-1, AC-2: pure discovery logic, testable on any OS.
 *
 * The JNA provider (`platform.windows.JnaEqInstanceProvider`) takes raw
 * snapshots from Toolhelp, `EnumWindows`, `GetWindowThreadProcessId`,
 * `IsWindowVisible`, `GetWindowText`, `GetForegroundWindow` and process start
 * times, and feeds them into [InstanceDiscovery.discover]. All matching and
 * row-building rules live here.
 *
 * Assumed API (package `core`, no JNA):
 * ```
 * data class ProcessSnapshot(processId: Int, executableName: String,
 *     processStartTime: Long?, executablePath: String?)
 * data class WindowSnapshot(windowHandle: Long, processId: Int,
 *     windowTitle: String, visible: Boolean)
 * data class EqProcess(processId: Int, processStartTime: Long,
 *     executableName: String, executablePath: String?, windows: List<WindowInfo>)
 * object InstanceDiscovery {
 *     const val DEFAULT_EXECUTABLE_NAME = "eqgame.exe"
 *     fun discover(executableName: String, processes: List<ProcessSnapshot>,
 *         windows: List<WindowSnapshot>, foregroundWindow: Long?): List<EqProcess>
 *     fun instances(processes: List<EqProcess>): List<EqInstance>
 * }
 * ```
 * `executableName` in a snapshot is the file name only (Toolhelp `szExeFile`).
 * `processStartTime` is null when it could not be read (process exited or not
 * queryable); `foregroundWindow` is null when `GetForegroundWindow` returns NULL.
 */
class InstanceDiscoveryTest {

    private val eqStart1 = 133_500_000_000_000_001L
    private val eqStart2 = 133_500_000_000_000_002L

    private fun proc(pid: Int, name: String, start: Long? = 133_000_000_000_000_000L + pid, path: String? = null) =
        ProcessSnapshot(processId = pid, executableName = name, processStartTime = start, executablePath = path)

    private fun win(hwnd: Long, pid: Int, title: String = "EverQuest", visible: Boolean = true) =
        WindowSnapshot(windowHandle = hwnd, processId = pid, windowTitle = title, visible = visible)

    private fun discover(
        processes: List<ProcessSnapshot>,
        windows: List<WindowSnapshot> = emptyList(),
        foreground: Long? = null,
        exe: String = InstanceDiscovery.DEFAULT_EXECUTABLE_NAME,
    ) = InstanceDiscovery.discover(
        executableName = exe,
        processes = processes,
        windows = windows,
        foregroundWindow = foreground,
    )

    // ---- AC-1: process matching -------------------------------------------------

    @Test
    fun `AC-1 default configured executable name is eqgame exe`() {
        assertEquals("eqgame.exe", InstanceDiscovery.DEFAULT_EXECUTABLE_NAME)
    }

    @Test
    fun `AC-1 lists a process whose executable name equals the configured name`() {
        val result = discover(listOf(proc(100, "eqgame.exe"), proc(200, "explorer.exe")))
        assertEquals(listOf(100), result.map { it.processId })
    }

    @Test
    fun `AC-1 matches executable name case-insensitively`() {
        val result = discover(
            listOf(proc(100, "EQGAME.EXE"), proc(200, "EqGame.Exe"), proc(300, "eqgame.exe")),
        )
        assertEquals(setOf(100, 200, 300), result.map { it.processId }.toSet())
    }

    @Test
    fun `AC-1 configured name is itself matched case-insensitively`() {
        val result = discover(listOf(proc(100, "eqgame.exe")), exe = "EQGame.EXE")
        assertEquals(listOf(100), result.map { it.processId })
    }

    @Test
    fun `AC-1 lists every matching process, not only the first`() {
        val result = discover(
            listOf(proc(100, "eqgame.exe"), proc(150, "notepad.exe"), proc(200, "eqgame.exe"), proc(300, "eqgame.exe")),
        )
        assertEquals(setOf(100, 200, 300), result.map { it.processId }.toSet())
        assertEquals(3, result.size)
    }

    @Test
    fun `AC-1 does not match names that only contain or resemble the configured name`() {
        val result = discover(
            listOf(
                proc(1, "myeqgame.exe"),
                proc(2, "eqgame.exe.bak"),
                proc(3, "eqgame"),
                proc(4, "eqgame2.exe"),
                proc(5, " eqgame.exe"),
            ),
        )
        assertTrue(result.isEmpty(), "Only an exact (case-insensitive) name match is an EQ process, got $result")
    }

    @Test
    fun `AC-1 uses a non-default configured executable name`() {
        val result = discover(
            listOf(proc(100, "eqgame.exe"), proc(200, "testclient.exe")),
            exe = "testclient.exe",
        )
        assertEquals(listOf(200), result.map { it.processId })
    }

    @Test
    fun `AC-1 returns an empty list when no process matches`() {
        assertTrue(discover(listOf(proc(1, "explorer.exe"), proc(2, "java.exe"))).isEmpty())
        assertTrue(discover(emptyList()).isEmpty())
    }

    @Test
    fun `AC-1 lists a matching process even when it has no top-level windows`() {
        val result = discover(listOf(proc(100, "eqgame.exe")), windows = emptyList())
        assertEquals(1, result.size)
        assertEquals(100, result.single().processId)
        assertTrue(result.single().windows.isEmpty())
    }

    @Test
    fun `AC-1 keeps PID, start time, executable name and path of the matched process`() {
        val result = discover(listOf(proc(100, "EQGame.exe", start = eqStart1, path = "C:\\EQ\\EQGame.exe")))
        val p = result.single()
        assertEquals(100, p.processId)
        assertEquals(eqStart1, p.processStartTime)
        assertEquals("EQGame.exe", p.executableName)
        assertEquals("C:\\EQ\\EQGame.exe", p.executablePath)
    }

    @Test
    fun `AC-1 executable path may be unknown without elevation`() {
        val p = discover(listOf(proc(100, "eqgame.exe", path = null))).single()
        assertEquals(null, p.executablePath)
    }

    @Test
    fun `AC-1 a matching process whose start time cannot be read is not listed as it has no stable identity`() {
        // Identity is PID + start time (design §4.1); without a start time the
        // target could never be revalidated (AC-4), so it is not offered.
        val result = discover(listOf(proc(100, "eqgame.exe", start = null), proc(200, "eqgame.exe", start = eqStart2)))
        assertEquals(listOf(200), result.map { it.processId })
    }

    // ---- AC-2: one row per top-level window ---------------------------------------

    @Test
    fun `AC-2 lists all top-level windows of a process, not only the first HWND`() {
        val result = discover(
            listOf(proc(100, "eqgame.exe")),
            windows = listOf(win(0x10, 100, "EQ splash"), win(0x20, 100, "EverQuest"), win(0x30, 100, "")),
        )
        assertEquals(listOf(0x10L, 0x20L, 0x30L), result.single().windows.map { it.windowHandle })
    }

    @Test
    fun `AC-2 each window row carries PID, process start time, HWND and title`() {
        val result = discover(
            listOf(proc(100, "eqgame.exe", start = eqStart1)),
            windows = listOf(win(0xABCDEF, 100, "EverQuest")),
        )
        val w = result.single().windows.single()
        assertEquals(
            WindowInfo(
                processId = 100,
                processStartTime = eqStart1,
                windowHandle = 0xABCDEFL,
                windowTitle = "EverQuest",
                visible = true,
                foreground = false,
            ),
            w,
        )
    }

    @Test
    fun `AC-2 visible flag is reported per window and invisible windows are still listed`() {
        val result = discover(
            listOf(proc(100, "eqgame.exe")),
            windows = listOf(win(0x10, 100, visible = false), win(0x20, 100, visible = true)),
        )
        val byHwnd = result.single().windows.associateBy { it.windowHandle }
        assertFalse(byHwnd.getValue(0x10).visible)
        assertTrue(byHwnd.getValue(0x20).visible)
    }

    @Test
    fun `AC-2 windows with an empty title are still listed`() {
        val result = discover(listOf(proc(100, "eqgame.exe")), windows = listOf(win(0x10, 100, title = "")))
        assertEquals("", result.single().windows.single().windowTitle)
    }

    @Test
    fun `AC-2 only the foreground HWND is flagged as foreground`() {
        val result = discover(
            listOf(proc(100, "eqgame.exe"), proc(200, "eqgame.exe")),
            windows = listOf(win(0x10, 100), win(0x11, 100), win(0x20, 200)),
            foreground = 0x11,
        )
        val all = result.flatMap { it.windows }
        assertEquals(listOf(0x11L), all.filter { it.foreground }.map { it.windowHandle })
        assertEquals(3, all.size)
    }

    @Test
    fun `AC-2 no window is foreground when the foreground window belongs to another program`() {
        val result = discover(
            listOf(proc(100, "eqgame.exe"), proc(300, "notepad.exe")),
            windows = listOf(win(0x10, 100), win(0x99, 300, "Notepad")),
            foreground = 0x99,
        )
        assertTrue(result.flatMap { it.windows }.none { it.foreground })
    }

    @Test
    fun `AC-2 no window is foreground when there is no foreground window`() {
        val result = discover(listOf(proc(100, "eqgame.exe")), windows = listOf(win(0x10, 100)), foreground = null)
        assertFalse(result.single().windows.single().foreground)
    }

    @Test
    fun `AC-2 windows are grouped under their owning process across multiple processes`() {
        val result = discover(
            listOf(proc(100, "eqgame.exe", start = eqStart1), proc(200, "eqgame.exe", start = eqStart2)),
            windows = listOf(win(0x10, 100), win(0x20, 200), win(0x11, 100), win(0x21, 200)),
        )
        val byPid = result.associateBy { it.processId }
        assertEquals(listOf(0x10L, 0x11L), byPid.getValue(100).windows.map { it.windowHandle })
        assertEquals(listOf(0x20L, 0x21L), byPid.getValue(200).windows.map { it.windowHandle })
        assertTrue(byPid.getValue(100).windows.all { it.processId == 100 && it.processStartTime == eqStart1 })
        assertTrue(byPid.getValue(200).windows.all { it.processId == 200 && it.processStartTime == eqStart2 })
    }

    @Test
    fun `AC-2 windows of non-matching processes are not listed`() {
        val result = discover(
            listOf(proc(100, "eqgame.exe"), proc(300, "notepad.exe")),
            windows = listOf(win(0x10, 100), win(0x99, 300, "Notepad"), win(0x77, 999, "orphan")),
        )
        assertEquals(listOf(0x10L), result.flatMap { it.windows }.map { it.windowHandle })
    }

    // ---- AC-2: flattening to EqInstance (technical design §6) ------------------------

    @Test
    fun `AC-2 instances yields one EqInstance per top-level window of every process`() {
        val processes = discover(
            listOf(
                proc(100, "eqgame.exe", start = eqStart1, path = "C:\\EQ\\eqgame.exe"),
                proc(200, "eqgame.exe", start = eqStart2, path = null),
            ),
            windows = listOf(win(0x10, 100, "A"), win(0x11, 100, "B"), win(0x20, 200, "C")),
        )
        val instances = InstanceDiscovery.instances(processes)
        assertEquals(
            setOf(
                EqInstance(100, eqStart1, 0x10, "A", "C:\\EQ\\eqgame.exe"),
                EqInstance(100, eqStart1, 0x11, "B", "C:\\EQ\\eqgame.exe"),
                EqInstance(200, eqStart2, 0x20, "C", null),
            ),
            instances.toSet(),
        )
        assertEquals(3, instances.size)
    }

    @Test
    fun `AC-2 instances is empty for a matching process without windows`() {
        val processes = discover(listOf(proc(100, "eqgame.exe")))
        assertTrue(InstanceDiscovery.instances(processes).isEmpty())
    }
}
