package platform.windows

import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import core.DeliveryResult
import core.EqInstance
import core.VirtualKey
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

/**
 * T-6 / AC-5, AC-7: smoke tests for the JNA path of `PostMessageKeySender`
 * that need no EQ client. Nothing here posts to a real window.
 *
 * Assumed API: see `PostMessageKeySenderTest` (`JnaKeyMessageApi`,
 * `PostMessageKeySender()` defaulting to `JnaKeyMessageApi()`).
 *
 * Windows only; skipped unless `-PincludeWindowsTests`.
 */
@Tag("windows")
class PostMessageKeySenderWindowsTest {

    /** A handle value that is not a window (same convention as JnaWindowSystemTest). */
    private val bogusHwnd = 0x7FFF_FFF0L

    private val bogusTarget = EqInstance(
        processId = 0x7FFF_FFFC,
        processStartTime = 0L,
        windowHandle = bogusHwnd,
        windowTitle = "not a window",
        executablePath = null,
    )

    private fun foregroundHandle(): Long =
        User32.INSTANCE.GetForegroundWindow()?.pointer?.let { Pointer.nativeValue(it) } ?: 0L

    @Test
    fun `AC-5 MapVirtualKey returns a non-zero scan code for virtual key 0x31`() {
        // Exact value is layout-dependent (0x02 on US); only non-zero is asserted.
        assertNotEquals(0, JnaKeyMessageApi().mapVirtualKeyToScanCode(0x31))
    }

    @Test
    fun `AC-5 posting to a handle that is not a window reports false without throwing`() {
        assertFalse(JnaKeyMessageApi().postMessage(bogusHwnd, 0x0100, 0x31L, 0x0002_0001L))
    }

    @Test
    fun `AC-5 key-up lParam with the high bits set is accepted by the JNA binding without throwing`() {
        // 0xC0020001 does not fit a signed 32-bit int; it must reach PostMessage zero-extended.
        assertFalse(JnaKeyMessageApi().postMessage(bogusHwnd, 0x0101, 0x31L, 0xC002_0001L))
    }

    @Test
    fun `AC-5 sending key 1 to a handle that is not a window is ERROR without throwing`() {
        assertEquals(DeliveryResult.ERROR, PostMessageKeySender().sendKey(bogusTarget, VirtualKey(0x31)))
    }

    @Test
    fun `AC-7 a failed send does not change the foreground window`() {
        val before = foregroundHandle()
        PostMessageKeySender().sendKey(bogusTarget, VirtualKey(0x31))
        assertEquals(before, foregroundHandle())
    }
}
