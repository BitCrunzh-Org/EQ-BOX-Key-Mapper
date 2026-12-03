package platform.windows

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import core.EqProcess
import core.InstanceDiscovery
import core.ProcessSnapshot
import core.WindowSnapshot
import platform.EqInstanceProvider

/**
 * Lists running processes named [executableName] (case-insensitive) and all
 * their top-level windows (AC-1, AC-2).
 *
 * Uses a Toolhelp process snapshot, `EnumWindows`, `GetWindowThreadProcessId`,
 * `IsWindowVisible`, `GetWindowText` and `GetForegroundWindow`. Start time and
 * path are read with `PROCESS_QUERY_LIMITED_INFORMATION` only, so no
 * administrator rights are needed and no process memory is touched (AC-8).
 * Process start time is a raw Windows FILETIME (100 ns since 1601-01-01 UTC),
 * the same value [JnaWindowSystem.processStartTime] returns.
 */
class JnaEqInstanceProvider(
    private val executableName: String = InstanceDiscovery.DEFAULT_EXECUTABLE_NAME,
) : EqInstanceProvider {

    private val user32: User32 = User32.INSTANCE

    override fun findProcesses(): List<EqProcess> {
        val processes = Win32Processes.snapshotProcesses()
            .filter { (_, name) -> name.equals(executableName, ignoreCase = true) }
            .map { (pid, name) ->
                val details = Win32Processes.details(pid)
                ProcessSnapshot(
                    processId = pid,
                    executableName = name,
                    processStartTime = details.startTime,
                    executablePath = details.executablePath,
                )
            }
        if (processes.isEmpty()) return emptyList()

        val pids = processes.map { it.processId }.toSet()
        val windows = enumerateTopLevelWindows(pids)
        val foreground = user32.GetForegroundWindow().handleValue()

        return InstanceDiscovery.discover(executableName, processes, windows, foreground)
    }

    /** Top-level windows owned by one of [pids], in `EnumWindows` order. */
    private fun enumerateTopLevelWindows(pids: Set<Int>): List<WindowSnapshot> {
        val handles = mutableListOf<WinDef.HWND>()
        // Callback only records the handle; all queries happen after EnumWindows returns.
        val callback = object : WinUser.WNDENUMPROC {
            override fun callback(hWnd: WinDef.HWND?, data: Pointer?): Boolean {
                if (hWnd != null) handles += hWnd
                return true
            }
        }
        user32.EnumWindows(callback, null)

        return handles.mapNotNull { hwnd ->
            val handle = hwnd.handleValue() ?: return@mapNotNull null
            val pidRef = IntByReference()
            if (user32.GetWindowThreadProcessId(hwnd, pidRef) == 0) return@mapNotNull null
            val pid = pidRef.value
            if (pid !in pids) return@mapNotNull null
            WindowSnapshot(
                windowHandle = handle,
                processId = pid,
                windowTitle = windowTitle(hwnd),
                visible = user32.IsWindowVisible(hwnd),
            )
        }
    }

    private fun windowTitle(hwnd: WinDef.HWND): String {
        val length = user32.GetWindowTextLength(hwnd)
        if (length <= 0) return ""
        val buffer = CharArray(length + 1)
        val copied = user32.GetWindowText(hwnd, buffer, buffer.size)
        return if (copied <= 0) "" else Native.toString(buffer)
    }
}
