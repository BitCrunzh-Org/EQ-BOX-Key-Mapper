package platform.windows

import com.sun.jna.Native
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions

/** The Win32 calls [PostMessageKeySender] needs; a seam so the sender can be tested on any OS. */
interface KeyMessageApi {
    /** `MapVirtualKeyW(virtualKeyCode, MAPVK_VK_TO_VSC)`; 0 means no translation. */
    fun mapVirtualKeyToScanCode(virtualKeyCode: Int): Int

    /**
     * `PostMessageW(windowHandle, message, wParam, lParam)`; true if the API
     * returned non-zero. [lParam] is the zero-extended unsigned 32-bit value.
     */
    fun postMessage(windowHandle: Long, message: Int, wParam: Long, lParam: Long): Boolean
}

/** [KeyMessageApi] backed by user32 via JNA. */
class JnaKeyMessageApi : KeyMessageApi {

    override fun mapVirtualKeyToScanCode(virtualKeyCode: Int): Int =
        KeyMessageUser32.INSTANCE.MapVirtualKey(virtualKeyCode, MAPVK_VK_TO_VSC)

    override fun postMessage(windowHandle: Long, message: Int, wParam: Long, lParam: Long): Boolean =
        KeyMessageUser32.INSTANCE.PostMessage(hwndOf(windowHandle), message, WinDef.WPARAM(wParam), WinDef.LPARAM(lParam))

    private companion object {
        const val MAPVK_VK_TO_VSC = 0
    }
}

/**
 * Minimal user32 binding. jna-platform's `User32.PostMessage` returns void,
 * so the result could not be checked, and it has no plain `MapVirtualKey`.
 * The unicode function mapper resolves these to `PostMessageW` / `MapVirtualKeyW`.
 */
@Suppress("FunctionName")
internal interface KeyMessageUser32 : StdCallLibrary {
    fun PostMessage(hWnd: WinDef.HWND, msg: Int, wParam: WinDef.WPARAM, lParam: WinDef.LPARAM): Boolean

    fun MapVirtualKey(code: Int, mapType: Int): Int

    companion object {
        val INSTANCE: KeyMessageUser32 by lazy {
            Native.load("user32", KeyMessageUser32::class.java, W32APIOptions.DEFAULT_OPTIONS)
        }
    }
}
