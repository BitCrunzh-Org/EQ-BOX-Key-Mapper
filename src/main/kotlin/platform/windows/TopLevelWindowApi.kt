package platform.windows

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference

/** One top-level window as seen by `EnumWindows` (spec 002 AC-3). */
data class TopLevelWindow(
    val windowHandle: Long,
    /** From `GetWindowThreadProcessId`. */
    val processId: Int,
    /** From `GetClassNameW`. */
    val className: String,
    /** From `GetWindowTextW`. */
    val title: String,
)

/** Top-level window enumeration; a seam so [DiEmWinKeySender] can be tested on any OS. */
interface TopLevelWindowApi {
    /** Every top-level window on the desktop, hidden ones included. May throw on failure. */
    fun topLevelWindows(): List<TopLevelWindow>
}

/**
 * [TopLevelWindowApi] backed by user32 via JNA: `EnumWindows`,
 * `GetWindowThreadProcessId`, `GetClassNameW`, `GetWindowTextW`. Read-only
 * window queries; no process is opened.
 */
class JnaTopLevelWindowApi : TopLevelWindowApi {

    private val user32: User32 = User32.INSTANCE

    override fun topLevelWindows(): List<TopLevelWindow> {
        val handles = mutableListOf<WinDef.HWND>()
        // Callback only records the handle; all queries happen after EnumWindows returns.
        val callback = object : WinUser.WNDENUMPROC {
            override fun callback(hWnd: WinDef.HWND?, data: Pointer?): Boolean {
                if (hWnd != null) handles += hWnd
                return true
            }
        }
        if (!user32.EnumWindows(callback, null)) {
            throw IllegalStateException("EnumWindows failed, error ${Native.getLastError()}")
        }

        return handles.mapNotNull { hwnd ->
            val handle = hwnd.handleValue() ?: return@mapNotNull null
            val pid = IntByReference()
            // Thread id 0: the window was destroyed after enumeration.
            if (user32.GetWindowThreadProcessId(hwnd, pid) == 0) return@mapNotNull null
            TopLevelWindow(
                windowHandle = handle,
                processId = pid.value,
                className = className(hwnd),
                title = title(hwnd),
            )
        }
    }

    private fun className(hwnd: WinDef.HWND): String {
        val buffer = CharArray(CLASS_NAME_CAPACITY)
        val copied = user32.GetClassName(hwnd, buffer, buffer.size)
        return if (copied <= 0) "" else Native.toString(buffer)
    }

    private fun title(hwnd: WinDef.HWND): String {
        val length = user32.GetWindowTextLength(hwnd)
        if (length <= 0) return ""
        val buffer = CharArray(length + 1)
        val copied = user32.GetWindowText(hwnd, buffer, buffer.size)
        return if (copied <= 0) "" else Native.toString(buffer)
    }

    private companion object {
        /** Window class names are at most 256 characters. */
        const val CLASS_NAME_CAPACITY = 257
    }
}
