package platform.windows

import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import core.DeliveryResult
import core.EqInstance
import core.VirtualKey
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import platform.BackgroundKeySender
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 002 T-2 / AC-2, AC-3, AC-4, AC-8: smoke tests for the JNA defaults of the
 * message-variant senders that need no EQ client. Nothing here posts to a
 * real window: targets are a handle that is not a window and a PID that is
 * not running.
 *
 * Assumed API: see `PostActivateKeySenderTest`, `PostCharKeySenderTest`,
 * `DiEmWinKeySenderTest` (no-argument constructors use the JNA seams).
 *
 * Windows only; skipped unless `-PincludeWindowsTests`.
 */
@Tag("windows")
class MessageVariantSendersWindowsTest {

    private val bogusHwnd = 0x7FFF_FFF0L
    private val bogusPid = 0x7FFF_FFFC

    private val bogusTarget = EqInstance(
        processId = bogusPid,
        processStartTime = 0L,
        windowHandle = bogusHwnd,
        windowTitle = "not a window",
        executablePath = null,
    )

    private fun foregroundHandle(): Long =
        User32.INSTANCE.GetForegroundWindow()?.pointer?.let { Pointer.nativeValue(it) } ?: 0L

    private fun assertForegroundUnchanged(sender: BackgroundKeySender) {
        val before = foregroundHandle()
        sender.sendKey(bogusTarget, VirtualKey(0x31))
        assertEquals(before, foregroundHandle())
    }

    @Test
    fun `AC-2 post-activate to a handle that is not a window is ERROR without throwing`() {
        assertEquals(DeliveryResult.ERROR, PostActivateKeySender().sendKey(bogusTarget, VirtualKey(0x31)))
    }

    @Test
    fun `AC-2 post-activate never changes the real foreground window`() {
        assertForegroundUnchanged(PostActivateKeySender())
    }

    @Test
    fun `AC-4 post-char to a handle that is not a window is ERROR without throwing`() {
        assertEquals(DeliveryResult.ERROR, PostCharKeySender().sendKey(bogusTarget, VirtualKey(0x31)))
    }

    @Test
    fun `AC-4 post-char does not change the foreground window`() {
        assertForegroundUnchanged(PostCharKeySender())
    }

    @Test
    fun `AC-3 post-diemwin for a process that is not running is TARGET_NOT_FOUND`() {
        assertEquals(DeliveryResult.TARGET_NOT_FOUND, DiEmWinKeySender().sendKey(bogusTarget, VirtualKey(0x31)))
    }

    @Test
    fun `AC-3 post-diemwin does not change the foreground window`() {
        assertForegroundUnchanged(DiEmWinKeySender())
    }

    @Test
    fun `AC-3 window enumeration lists windows and none for a PID that is not running`() {
        val all = JnaTopLevelWindowApi().topLevelWindows()
        assertTrue(all.isNotEmpty(), "An interactive Windows desktop has at least one top-level window")
        assertTrue(all.all { it.windowHandle != 0L }, "Null handles listed: $all")
        assertTrue(all.none { it.processId == bogusPid })
    }
}
