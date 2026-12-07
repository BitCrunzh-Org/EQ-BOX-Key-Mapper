package platform.windows

import core.DeliveryMethod
import core.DeliveryResult
import core.EqInstance
import core.FocusHopStep
import core.TargetValidator
import core.VirtualKey
import org.junit.jupiter.api.Test
import platform.BackgroundKeySender
import platform.FakeForegroundControl
import platform.FakeWindowSystem
import platform.ForegroundControl
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * 002 T-4 / AC-5, AC-8, AC-9: `FocusHopKeySender` is the `focus-hop`
 * [BackgroundKeySender]. It runs `core.FocusHopPlan` (T-3) against a
 * [ForegroundControl] and returns the plan's result unchanged, keeping the
 * plan's `FocusHopReport` for the CLI to log (AC-6, printed in T-5).
 *
 * Runs on any OS against [FakeForegroundControl] and [FakeWindowSystem]; the
 * step logic itself is covered by `core.FocusHopPlanTest`, so these tests only
 * pin the wiring: passthrough, report exposure, never throwing.
 *
 * Assumed API (package `platform.windows`, all in `FocusHopKeySender.kt`,
 * the only file AC-7 lets use `SendInput` / `SetForegroundWindow`):
 * ```
 * class FocusHopKeySender(
 *     foreground: ForegroundControl = JnaForegroundControl(),
 *     validator: TargetValidator = TargetValidator(JnaWindowSystem()),
 *     nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
 * ) : BackgroundKeySender {
 *     /** Runs FocusHopPlan.execute; returns its result. Never throws. */
 *     override fun sendKey(instance: EqInstance, key: VirtualKey): DeliveryResult
 *     /** Report of the most recent sendKey call; null before the first. */
 *     val lastReport: FocusHopReport?
 * }
 *
 * /** JNA ForegroundControl: GetForegroundWindow, SetForegroundWindow, SendInput. */
 * class JnaForegroundControl : ForegroundControl
 * ```
 * `JnaForegroundControl` contract (smoke-tested in `FocusHopKeySenderWindowsTest`):
 * `foregroundWindow()` maps a NULL foreground to null; `requestForeground`
 * returns false for handle 0 or a handle that is not a window;
 * `sendKeyViaSystemInput` sends key-down and key-up (scan code or VK) and
 * returns true only if `SendInput` reports both events inserted. No other
 * focus-changing call (`AllowSetForegroundWindow`, `AttachThreadInput`, ...)
 * is allowed (AC-7 exemption, see `app.ForegroundAndInjectionSafetyTest`).
 */
class FocusHopKeySenderTest {

    private val pid = 4242
    private val startTime = 133_000_000_000_000_000L
    private val targetHwnd = 0x000A_0B0CL
    private val originalHwnd = 0x0000_0C0DL
    private val key1 = VirtualKey(0x31)

    private val target = EqInstance(
        processId = pid,
        processStartTime = startTime,
        windowHandle = targetHwnd,
        windowTitle = "EverQuest",
        executablePath = null,
    )

    private val windows = FakeWindowSystem().apply { addWindow(targetHwnd, pid, startTime) }
    private val fg = FakeForegroundControl(initialForeground = originalHwnd)
    private val sender = FocusHopKeySender(fg, TargetValidator(windows)) { fg.now }

    // --- Passthrough of the plan's result (AC-5, AC-8) -----------------------

    @Test
    fun `AC-5 target confirmed foreground sends 1 via system input and returns API_CALL_SUCCEEDED`() {
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, sender.sendKey(target, key1))
        assertEquals(listOf(FakeForegroundControl.SentKey(key1, targetHwnd)), fg.sentKeys)
    }

    @Test
    fun `AC-5 original foreground window is restored after the hop`() {
        sender.sendKey(target, key1)
        assertEquals(originalHwnd, fg.foreground)
    }

    @Test
    fun `AC-5 Windows refusing the foreground request sends nothing and returns UNSUPPORTED_INPUT_METHOD`() {
        fg.refusedHandles += targetHwnd
        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, sender.sendKey(target, key1))
        assertEquals(emptyList(), fg.sentKeys)
    }

    @Test
    fun `AC-5 request reported as accepted but another window foreground sends nothing`() {
        fg.requestsLieFor += targetHwnd
        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, sender.sendKey(target, key1))
        assertEquals(emptyList(), fg.sentKeys)
    }

    @Test
    fun `AC-5 window that no longer exists returns TARGET_NO_LONGER_VALID without touching the foreground`() {
        windows.windowOwners.remove(targetHwnd)
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, sender.sendKey(target, key1))
        assertEquals(emptyList(), fg.requestedHandles)
        assertEquals(emptyList(), fg.sentKeys)
        assertEquals(originalHwnd, fg.foreground)
    }

    @Test
    fun `AC-5 HWND owned by a restarted process returns TARGET_NO_LONGER_VALID and sends nothing`() {
        windows.processStartTimes[pid] = startTime + 1
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, sender.sendKey(target, key1))
        assertEquals(emptyList(), fg.requestedHandles)
        assertEquals(emptyList(), fg.sentKeys)
    }

    @Test
    fun `AC-5 HWND reused by another PID returns TARGET_NO_LONGER_VALID and sends nothing`() {
        windows.addWindow(targetHwnd, pid + 1, startTime)
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, sender.sendKey(target, key1))
        assertEquals(emptyList(), fg.sentKeys)
    }

    @Test
    fun `AC-8 rejected system input is ERROR, never API_CALL_SUCCEEDED`() {
        fg.sendKeySucceeds = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, key1))
    }

    @Test
    fun `AC-5 never sends a key while a window other than the target is foreground`() {
        sender.sendKey(target, key1)
        fg.refusedHandles += targetHwnd
        sender.sendKey(target, key1)
        fg.refusedHandles.clear()
        fg.requestsLieFor += targetHwnd
        sender.sendKey(target, key1)
        assertTrue(fg.sentKeys.all { it.foregroundAtSend == targetHwnd }, "${fg.sentKeys}")
    }

    @Test
    fun `AC-5 sendKey returns exactly the result in the report`() {
        val scenarios = mapOf<String, (FakeWindowSystem, FakeForegroundControl) -> Unit>(
            "confirmed" to { _, _ -> },
            "refused" to { _, f -> f.refusedHandles += targetHwnd },
            "send rejected" to { _, f -> f.sendKeySucceeds = false },
            "window gone" to { w, _ -> w.windowOwners.remove(targetHwnd) },
            "restore refused" to { _, f -> f.refusedHandles += originalHwnd },
        )
        for ((name, setUp) in scenarios) {
            val w = FakeWindowSystem().apply { addWindow(targetHwnd, pid, startTime) }
            val f = FakeForegroundControl(originalHwnd)
            setUp(w, f)
            val s = FocusHopKeySender(f, TargetValidator(w)) { f.now }
            val result = s.sendKey(target, key1)
            assertEquals(assertNotNull(s.lastReport, name).result, result, name)
        }
    }

    // --- Report exposed for logging (AC-6 data; printed by T-5) --------------

    @Test
    fun `AC-5 lastReport is null before the first send`() {
        assertNull(sender.lastReport)
    }

    @Test
    fun `AC-5 lastReport after a successful hop has method focus-hop, all five steps, restored and elapsed time`() {
        sender.sendKey(target, key1)
        val report = assertNotNull(sender.lastReport)
        assertEquals(DeliveryMethod.FOCUS_HOP, report.method)
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, report.result)
        assertEquals(
            listOf(
                FocusHopStep.REMEMBER_FOREGROUND,
                FocusHopStep.REVALIDATE_TARGET,
                FocusHopStep.REQUEST_FOREGROUND,
                FocusHopStep.SEND_KEY,
                FocusHopStep.RESTORE_FOREGROUND,
            ),
            report.steps.map { it.step },
        )
        assertTrue(report.steps.all { it.succeeded }, "${report.steps}")
        assertTrue(report.restored)
    }

    @Test
    fun `AC-5 elapsed time comes from the injected clock`() {
        // FakeForegroundControl: 10 ms per foreground request, 5 ms per key send.
        sender.sendKey(target, key1)
        assertEquals(25L, assertNotNull(sender.lastReport).elapsedMillis)
    }

    @Test
    fun `AC-5 lastReport after a refused request shows no SEND_KEY step and a restore attempt`() {
        fg.refusedHandles += targetHwnd
        sender.sendKey(target, key1)
        val report = assertNotNull(sender.lastReport)
        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, report.result)
        assertTrue(report.steps.none { it.step == FocusHopStep.SEND_KEY }, "${report.steps}")
        assertEquals(FocusHopStep.RESTORE_FOREGROUND, report.steps.last().step)
    }

    @Test
    fun `AC-5 lastReport after an invalid target has no foreground steps and no elapsed time`() {
        windows.windowOwners.remove(targetHwnd)
        sender.sendKey(target, key1)
        val report = assertNotNull(sender.lastReport)
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, report.result)
        assertTrue(report.steps.none { it.step == FocusHopStep.REQUEST_FOREGROUND }, "${report.steps}")
        assertNull(report.elapsedMillis)
    }

    @Test
    fun `AC-5 failed restore is visible in lastReport but does not change the result`() {
        fg.refusedHandles += originalHwnd
        val result = sender.sendKey(target, key1)
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, result)
        val report = assertNotNull(sender.lastReport)
        assertFalse(report.restored)
    }

    @Test
    fun `AC-5 each send replaces lastReport`() {
        sender.sendKey(target, key1)
        val first = assertNotNull(sender.lastReport)
        fg.refusedHandles += targetHwnd
        sender.sendKey(target, key1)
        val second = assertNotNull(sender.lastReport)
        assertNotEquals(first, second)
        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, second.result)
    }

    // --- Never throws (BackgroundKeySender contract, AC-8) -------------------

    @Test
    fun `AC-8 exception from the key send is ERROR, not thrown`() {
        fg.sendKeyThrows = IllegalStateException("simulated native failure")
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, key1))
        assertEquals(DeliveryResult.ERROR, assertNotNull(sender.lastReport).result)
    }

    @Test
    fun `AC-8 ForegroundControl throwing everywhere is reported, not thrown, and nothing is sent`() {
        var sends = 0
        val broken = object : ForegroundControl {
            override fun foregroundWindow(): Long? = throw IllegalStateException("GetForegroundWindow failed")
            override fun requestForeground(windowHandle: Long): Boolean = throw UnsatisfiedLinkError("no user32")
            override fun sendKeyViaSystemInput(key: VirtualKey): Boolean {
                sends++
                return true
            }
        }
        val s = FocusHopKeySender(broken, TargetValidator(windows)) { 0L }
        val result = s.sendKey(target, key1)
        assertNotEquals(DeliveryResult.API_CALL_SUCCEEDED, result)
        assertEquals(0, sends)
        assertEquals(result, assertNotNull(s.lastReport).result)
    }

    // --- AC-9: only the forwarded key ----------------------------------------

    @Test
    fun `AC-9 forwards exactly the requested key once per send and nothing else`() {
        sender.sendKey(target, key1)
        sender.sendKey(target, key1)
        assertEquals(listOf(key1, key1), fg.sentKeys.map { it.key })
    }

    @Test
    fun `AC-5 FocusHopKeySender is a BackgroundKeySender`() {
        val asSender: BackgroundKeySender = sender
        assertSame(sender, asSender)
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, asSender.sendKey(target, key1))
    }
}
