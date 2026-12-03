package platform.windows

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Tlhelp32
import com.sun.jna.platform.win32.Win32Exception
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.ptr.IntByReference

/** HWND <-> Long conversion (HWND values are carried as Long outside this package). */
internal fun WinDef.HWND?.handleValue(): Long? = this?.pointer?.let { Pointer.nativeValue(it) }?.takeIf { it != 0L }

internal fun hwndOf(windowHandle: Long): WinDef.HWND = WinDef.HWND(Pointer(windowHandle))

/** Process start time and image path, read with one limited-information handle. */
internal data class ProcessDetails(val startTime: Long?, val executablePath: String?)

/**
 * Read-only process queries for discovery and revalidation.
 *
 * Processes are opened with `PROCESS_QUERY_LIMITED_INFORMATION` only, which
 * works without administrator rights (AC-8). No process memory is accessed and
 * every handle is closed.
 */
internal object Win32Processes {

    private val kernel32: Kernel32 = Kernel32.INSTANCE

    /** PID and executable file name of every running process (Toolhelp snapshot). */
    fun snapshotProcesses(): List<Pair<Int, String>> {
        val snapshot = kernel32.CreateToolhelp32Snapshot(Tlhelp32.TH32CS_SNAPPROCESS, WinDef.DWORD(0))
        if (snapshot == null || snapshot == WinBase.INVALID_HANDLE_VALUE) {
            throw Win32Exception(Native.getLastError())
        }
        try {
            val result = mutableListOf<Pair<Int, String>>()
            val entry = Tlhelp32.PROCESSENTRY32.ByReference()
            var more = kernel32.Process32First(snapshot, entry)
            while (more) {
                result += entry.th32ProcessID.toInt() to Native.toString(entry.szExeFile)
                more = kernel32.Process32Next(snapshot, entry)
            }
            return result
        } finally {
            kernel32.CloseHandle(snapshot)
        }
    }

    /**
     * Start time and image path of [processId]. Both are null when the
     * process does not exist or cannot be opened with limited query rights.
     */
    fun details(processId: Int): ProcessDetails =
        withLimitedQueryHandle(processId) { ProcessDetails(startTime(it), imagePath(it)) }
            ?: ProcessDetails(null, null)

    /**
     * Process creation time from `GetProcessTimes` as a raw Windows FILETIME:
     * 100-nanosecond intervals since 1601-01-01 UTC. Null if unreadable.
     */
    fun startTime(processId: Int): Long? = withLimitedQueryHandle(processId) { startTime(it) }

    /** Opens [processId] with `PROCESS_QUERY_LIMITED_INFORMATION`, runs [block], always closes the handle. */
    private fun <T> withLimitedQueryHandle(processId: Int, block: (WinNT.HANDLE) -> T): T? {
        val handle = kernel32.OpenProcess(WinNT.PROCESS_QUERY_LIMITED_INFORMATION, false, processId)
            ?: return null
        try {
            return block(handle)
        } finally {
            kernel32.CloseHandle(handle)
        }
    }

    private fun startTime(handle: WinNT.HANDLE): Long? {
        val creation = WinBase.FILETIME()
        val exit = WinBase.FILETIME()
        val kernel = WinBase.FILETIME()
        val user = WinBase.FILETIME()
        if (!kernel32.GetProcessTimes(handle, creation, exit, kernel, user)) return null
        return (creation.dwHighDateTime.toLong() shl 32) or (creation.dwLowDateTime.toLong() and 0xFFFF_FFFFL)
    }

    private fun imagePath(handle: WinNT.HANDLE): String? {
        val buffer = CharArray(IMAGE_PATH_CAPACITY)
        val size = IntByReference(buffer.size)
        if (!kernel32.QueryFullProcessImageName(handle, 0, buffer, size)) return null
        return String(buffer, 0, size.value)
    }

    /** Large enough for long (`\\?\`) paths. */
    private const val IMAGE_PATH_CAPACITY = 32_768
}
