package platform.windows

import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import core.DeliveryResult
import core.EqInstance
import core.FocusHopStep
import core.VirtualKey
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 002 T-4 / AC-5, AC-7: smoke tests for the JNA defaults of the focus hop
 * that are safe on a CI desktop. Nothing here makes a real window foreground
 * and nothing here calls `JnaForegroundControl.sendKeyViaSystemInput`, which
 * would type into whatever window is foreground. Targets are a handle that is
 * not a window and a PID that is not running.
 *
 * Assumed API: see `FocusHopKeySenderTest` (`FocusHopKeySender()` uses
 * `JnaForegroundControl` and `TargetValidator(JnaWindowSystem())`).
 *
 * Windows only; skipped unless `-PincludeWindowsTests`.
 */
@Tag("windows")
class FocusHopKeySenderWindowsTest {

    private val bogusHwnd = 0x7FFF_FFF0L
    private val bogusPid = 0x7FFF_FFFC

    private val bogusTarget = EqInstance(
        processId = bogusPid,
        processStartTime = 0L,
        windowHandle = bogusHwnd,
        windowTitle = "not a window",
        executablePath = null,
    )

    private fun foregroundHandle(): Long? =
        User32.INSTANCE.GetForegroundWindow()?.pointer?.let { Pointer.nativeValue(it) }?.takeIf { it != 0L }

    @Test
    fun `AC-5 focus-hop to a handle that is not a window is TARGET_NO_LONGER_VALID without throwing`() {
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, FocusHopKeySender().sendKey(bogusTarget, VirtualKey(0x31)))
    }

    @Test
    fun `AC-5 focus-hop to an invalid target never requests the foreground and leaves it unchanged`() {
        val before = foregroundHandle()
        val sender = FocusHopKeySender()
        sender.sendKey(bogusTarget, VirtualKey(0x31))
        assertEquals(before, foregroundHandle())
        val report = assertNotNull(sender.lastReport)
        assertTrue(
            report.steps.none { it.step == FocusHopStep.REQUEST_FOREGROUND || it.step == FocusHopStep.SEND_KEY },
            "${report.steps}",
        )
    }

    @Test
    fun `AC-5 JnaForegroundControl reports the same foreground window as GetForegroundWindow`() {
        assertEquals(foregroundHandle(), JnaForegroundControl().foregroundWindow())
    }

    @Test
    fun `AC-5 JnaForegroundControl request for a handle that is not a window is refused and changes nothing`() {
        val before = foregroundHandle()
        assertFalse(JnaForegroundControl().requestForeground(bogusHwnd))
        assertEquals(before, foregroundHandle())
    }

    @Test
    fun `AC-5 JnaForegroundControl request for handle 0 is refused and changes nothing`() {
        val before = foregroundHandle()
        assertFalse(JnaForegroundControl().requestForeground(0L))
        assertEquals(before, foregroundHandle())
    }
}
