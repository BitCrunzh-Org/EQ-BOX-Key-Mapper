package platform.windows

import com.sun.jna.platform.win32.BaseTSD
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import core.DeliveryMethod
import core.DeliveryResult
import core.EqInstance
import core.FocusHopPlan
import core.FocusHopReport
import core.TargetValidator
import core.VirtualKey
import org.slf4j.LoggerFactory
import platform.BackgroundKeySender
import platform.ForegroundControl

/**
 * `focus-hop` (spec 002 AC-5): briefly makes the target foreground, sends the
 * key through the normal system input path, then restores the previous
 * foreground window. The step logic is [FocusHopPlan]; this class only wires
 * it to Windows and keeps the [FocusHopReport] for logging (AC-6).
 *
 * This file is the only one the AC-7 safety test lets use the foreground
 * request and system-input APIs, and only those two. No other focus
 * workaround, no hooks and no keyboard-state reads (AC-9).
 */
class FocusHopKeySender(
    private val foreground: ForegroundControl = JnaForegroundControl(),
    private val validator: TargetValidator = TargetValidator(JnaWindowSystem()),
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
) : BackgroundKeySender {

    /** Report of the most recent [sendKey] call; null before the first. */
    @Volatile
    var lastReport: FocusHopReport? = null
        private set

    /** Runs the focus hop and returns the plan's result unchanged. Never throws. */
    override fun sendKey(instance: EqInstance, key: VirtualKey): DeliveryResult {
        val report = try {
            FocusHopPlan(foreground, validator, nowMillis).execute(instance, key)
        } catch (e: Throwable) {
            log.warn("focus-hop failed for pid={} hwnd={}", instance.processId, instance.windowHandle, e)
            FocusHopReport(DeliveryMethod.FOCUS_HOP, DeliveryResult.ERROR, emptyList(), restored = false, elapsedMillis = null)
        }
        lastReport = report
        return report.result
    }

    private companion object {
        val log = LoggerFactory.getLogger(FocusHopKeySender::class.java)
    }
}

/** [ForegroundControl] backed by user32 via JNA. */
class JnaForegroundControl : ForegroundControl {

    private val user32: User32 by lazy { User32.INSTANCE }

    override fun foregroundWindow(): Long? = user32.GetForegroundWindow().handleValue()

    override fun requestForeground(windowHandle: Long): Boolean {
        if (windowHandle == 0L) return false
        val hwnd = hwndOf(windowHandle)
        if (!user32.IsWindow(hwnd)) return false
        return user32.SetForegroundWindow(hwnd)
    }

    override fun sendKeyViaSystemInput(key: VirtualKey): Boolean {
        val scanCode = KeyMessageUser32.INSTANCE.MapVirtualKey(key.code, MAPVK_VK_TO_VSC)

        @Suppress("UNCHECKED_CAST")
        val inputs = WinUser.INPUT().toArray(2) as Array<WinUser.INPUT>
        fillKeyboardInput(inputs[0], key.code, scanCode, flags = 0)
        fillKeyboardInput(inputs[1], key.code, scanCode, flags = KEYEVENTF_KEYUP)

        val inserted = user32.SendInput(WinDef.DWORD(inputs.size.toLong()), inputs, inputs[0].size())
        return inserted.toInt() == inputs.size
    }

    private fun fillKeyboardInput(input: WinUser.INPUT, virtualKeyCode: Int, scanCode: Int, flags: Int) {
        input.type = WinDef.DWORD(WinUser.INPUT.INPUT_KEYBOARD.toLong())
        input.input.setType("ki")
        input.input.ki.wVk = WinDef.WORD(virtualKeyCode.toLong())
        input.input.ki.wScan = WinDef.WORD(scanCode.toLong())
        input.input.ki.dwFlags = WinDef.DWORD(flags.toLong())
        input.input.ki.time = WinDef.DWORD(0)
        input.input.ki.dwExtraInfo = BaseTSD.ULONG_PTR(0)
    }

    private companion object {
        const val MAPVK_VK_TO_VSC = 0
        const val KEYEVENTF_KEYUP = 0x0002
    }
}
