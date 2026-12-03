package platform.windows

import com.sun.jna.platform.win32.User32
import com.sun.jna.ptr.IntByReference
import platform.WindowSystem

/**
 * [WindowSystem] backed by user32/kernel32 via JNA (AC-4 support).
 *
 * [processStartTime] returns the process creation time from `GetProcessTimes`
 * as a raw Windows FILETIME (100-nanosecond intervals since 1601-01-01 UTC),
 * read with `PROCESS_QUERY_LIMITED_INFORMATION` only (AC-8).
 */
class JnaWindowSystem : WindowSystem {

    private val user32: User32 = User32.INSTANCE

    override fun isWindow(windowHandle: Long): Boolean =
        windowHandle != 0L && user32.IsWindow(hwndOf(windowHandle))

    override fun windowProcessId(windowHandle: Long): Int? {
        if (windowHandle == 0L) return null
        val pid = IntByReference()
        val threadId = user32.GetWindowThreadProcessId(hwndOf(windowHandle), pid)
        return if (threadId == 0 || pid.value == 0) null else pid.value
    }

    override fun processStartTime(processId: Int): Long? = Win32Processes.startTime(processId)
}
