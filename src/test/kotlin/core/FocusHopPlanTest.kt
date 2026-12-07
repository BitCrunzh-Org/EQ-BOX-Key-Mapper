package core

import org.junit.jupiter.api.Test
import platform.FakeForegroundControl
import platform.FakeWindowSystem
import platform.WindowSystem
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Spec 002, T-3 / AC-5, AC-6: focus-hop step sequence and decision logic,
 * pure Kotlin, driven by fakes (plan.md: `core.FocusHopPlan` driven by a
 * `platform.ForegroundControl` interface).
 *
 * `ForegroundControl` lives in `platform` (no JNA), next to `WindowSystem`.
 * `core` already depends on `platform` (`TargetValidator` uses
 * `platform.WindowSystem`); `PackageLayoutTest` only forbids `core` ->
 * `platform.windows` / `app`, so this keeps the architecture rules.
 *
 * Assumed API:
 * ```
 * // package platform (no JNA)
 * interface ForegroundControl {
 *     /** Current foreground HWND (GetForegroundWindow), or null if none. */
 *     fun foregroundWindow(): Long?
 *     /** Asks Windows to make [windowHandle] foreground; false if Windows refused. */
 *     fun requestForeground(windowHandle: Long): Boolean
 *     /** Sends key-down + key-up for [key] through the normal system input path;
 *      *  true only if the API accepted both events. */
 *     fun sendKeyViaSystemInput(key: VirtualKey): Boolean
 * }
 *
 * // package core
 * enum class FocusHopStep {
 *     REMEMBER_FOREGROUND,  // AC-5 (a)
 *     REVALIDATE_TARGET,    // AC-5 (b)
 *     REQUEST_FOREGROUND,   // AC-5 (c), succeeded = request accepted AND confirmed
 *     SEND_KEY,             // AC-5 (d)
 *     RESTORE_FOREGROUND,   // AC-5 (e), succeeded = request accepted AND confirmed
 * }
 * data class FocusHopStepResult(val step: FocusHopStep, val succeeded: Boolean)
 * data class FocusHopReport(
 *     val method: DeliveryMethod,          // always DeliveryMethod.FOCUS_HOP
 *     val result: DeliveryResult,
 *     val steps: List<FocusHopStepResult>, // steps that ran, in order
 *     val restored: Boolean,               // original foreground confirmed back
 *     val elapsedMillis: Long?,            // start of (c) to end of (e); null if (c) never ran
 * )
 * class FocusHopPlan(
 *     foreground: ForegroundControl,
 *     validator: TargetValidator,
 *     nowMillis: () -> Long,               // injectable monotonic clock
 * ) {
 *     /** Never throws. */
 *     fun execute(target: EqInstance, key: VirtualKey): FocusHopReport
 * }
 * ```
 *
 * Decisions encoded here (derived from spec AC-5/AC-6/AC-8 and plan.md):
 * - "Windows confirms the target is now foreground" means the request was
 *   accepted AND `foregroundWindow()` then returns the target HWND. Anything
 *   else is AC-5 (f): nothing sent, `UNSUPPORTED_INPUT_METHOD`.
 * - plan.md "always try to restore": once step (c) has been attempted, step
 *   (e) is always attempted, including after a refused request or a failed
 *   send. If revalidation fails, steps (c)-(e) never run: the foreground is
 *   not touched at all.
 * - A failed restore does not change the result (the key-delivery API calls
 *   succeeded, AC-8); it is reported via `restored = false` and the
 *   `RESTORE_FOREGROUND` step (AC-6).
 * - A failed or throwing key send gives `ERROR`.
 */
class FocusHopPlanTest {

    private val pid = 4242
    private val startTime = 133_000_000_000_000_000L
    private val targetHwnd = 0x000A_0B0CL
    private val originalHwnd = 0x0000_0C0DL
    private val key = VirtualKey(0x31) // '1'

    private val target = EqInstance(
        processId = pid,
        processStartTime = startTime,
        windowHandle = targetHwnd,
        windowTitle = "EverQuest",
        executablePath = "C:\\EverQuest\\eqgame.exe",
    )

    private val windows = FakeWindowSystem().apply {
        addWindow(targetHwnd, pid, startTime)
        addWindow(originalHwnd, 777, 5L)
    }
    private val control = FakeForegroundControl(initialForeground = originalHwnd)

    private fun plan(windowSystem: WindowSystem = windows) =
        FocusHopPlan(control, TargetValidator(windowSystem), nowMillis = { control.now })

    private fun step(s: FocusHopStep, ok: Boolean) = FocusHopStepResult(s, ok)

    // --- target becomes foreground --------------------------------------------

    @Test
    fun `AC-5 sends the key once and returns API_CALL_SUCCEEDED when the target becomes foreground`() {
        val report = plan().execute(target, key)

        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, report.result)
        assertEquals(listOf(key), control.sentKeys.map { it.key })
    }

    @Test
    fun `AC-5 sends the key only while the target is foreground`() {
        plan().execute(target, key)

        assertTrue(control.sentKeys.isNotEmpty())
        assertTrue(control.sentKeys.all { it.foregroundAtSend == targetHwnd }, "Sent while foreground was not the target: ${control.sentKeys}")
    }

    @Test
    fun `AC-5 restores the remembered foreground window after sending`() {
        val report = plan().execute(target, key)

        assertEquals(originalHwnd, control.foreground)
        assertTrue(report.restored)
    }

    @Test
    fun `AC-5 asks for the target first and the remembered window last`() {
        plan().execute(target, key)

        assertEquals(targetHwnd, control.requestedHandles.first())
        assertEquals(originalHwnd, control.requestedHandles.last())
    }

    @Test
    fun `AC-6 step log records every step succeeding in order a to e`() {
        val report = plan().execute(target, key)

        assertEquals(
            listOf(
                step(FocusHopStep.REMEMBER_FOREGROUND, true),
                step(FocusHopStep.REVALIDATE_TARGET, true),
                step(FocusHopStep.REQUEST_FOREGROUND, true),
                step(FocusHopStep.SEND_KEY, true),
                step(FocusHopStep.RESTORE_FOREGROUND, true),
            ),
            report.steps,
        )
    }

    @Test
    fun `AC-6 report names the focus-hop method`() {
        assertEquals(DeliveryMethod.FOCUS_HOP, plan().execute(target, key).method)
    }

    // --- target refused (AC-5 f) ----------------------------------------------

    @Test
    fun `AC-5 sends nothing and reports UNSUPPORTED_INPUT_METHOD when Windows refuses the foreground request`() {
        control.refusedHandles += targetHwnd

        val report = plan().execute(target, key)

        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, report.result)
        assertTrue(control.sentKeys.isEmpty(), "Nothing may be sent when the foreground request is refused")
    }

    @Test
    fun `AC-5 leaves the original window foreground when the foreground request is refused`() {
        control.refusedHandles += targetHwnd

        val report = plan().execute(target, key)

        assertEquals(originalHwnd, control.foreground)
        assertTrue(report.restored)
    }

    @Test
    fun `AC-6 step log for a refused request shows request failed, no send, restore attempted`() {
        control.refusedHandles += targetHwnd

        val report = plan().execute(target, key)

        assertEquals(
            listOf(
                step(FocusHopStep.REMEMBER_FOREGROUND, true),
                step(FocusHopStep.REVALIDATE_TARGET, true),
                step(FocusHopStep.REQUEST_FOREGROUND, false),
                step(FocusHopStep.RESTORE_FOREGROUND, true),
            ),
            report.steps,
        )
    }

    @Test
    fun `AC-5 sends nothing when the request is accepted but another window ends up foreground`() {
        control.requestsLieFor += targetHwnd

        val report = plan().execute(target, key)

        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, report.result)
        assertTrue(control.sentKeys.isEmpty(), "Must never send while a non-target window is foreground")
    }

    @Test
    fun `AC-5 restores the original window when another window grabbed the foreground instead of the target`() {
        control.requestsLieFor += targetHwnd

        val report = plan().execute(target, key)

        assertEquals(originalHwnd, control.foreground)
        assertTrue(report.restored)
        assertTrue(report.steps.contains(step(FocusHopStep.REQUEST_FOREGROUND, false)))
    }

    // --- target invalid on revalidation (AC-5 b) --------------------------------

    @Test
    fun `AC-5 reports TARGET_NO_LONGER_VALID and sends nothing when the target window is gone`() {
        windows.windowOwners.remove(targetHwnd)

        val report = plan().execute(target, key)

        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, report.result)
        assertTrue(control.sentKeys.isEmpty())
    }

    @Test
    fun `AC-5 rejects a target whose process restarted with the same PID`() {
        windows.processStartTimes[pid] = startTime + 1

        val report = plan().execute(target, key)

        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, report.result)
        assertTrue(control.sentKeys.isEmpty())
    }

    @Test
    fun `AC-5 rejects a target whose HWND now belongs to another process`() {
        windows.addWindow(targetHwnd, processId = 9999, processStartTime = startTime)

        val report = plan().execute(target, key)

        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, report.result)
        assertTrue(control.sentKeys.isEmpty())
    }

    @Test
    fun `AC-5 does not touch the foreground window when the target is no longer valid`() {
        windows.windowOwners.remove(targetHwnd)

        plan().execute(target, key)

        assertTrue(control.requestedHandles.isEmpty(), "No foreground request may be made for an invalid target")
        assertEquals(originalHwnd, control.foreground)
    }

    @Test
    fun `AC-6 step log for an invalid target stops after revalidation with no timing`() {
        windows.windowOwners.remove(targetHwnd)

        val report = plan().execute(target, key)

        assertEquals(
            listOf(
                step(FocusHopStep.REMEMBER_FOREGROUND, true),
                step(FocusHopStep.REVALIDATE_TARGET, false),
            ),
            report.steps,
        )
        assertNull(report.elapsedMillis)
    }

    // --- key send fails ----------------------------------------------------------

    @Test
    fun `AC-5 reports ERROR and still restores the original window when the key send fails`() {
        control.sendKeySucceeds = false

        val report = plan().execute(target, key)

        assertEquals(DeliveryResult.ERROR, report.result)
        assertEquals(originalHwnd, control.foreground)
        assertTrue(report.restored)
    }

    @Test
    fun `AC-6 step log for a failed key send shows send failed and restore succeeded`() {
        control.sendKeySucceeds = false

        val report = plan().execute(target, key)

        assertEquals(
            listOf(
                step(FocusHopStep.REMEMBER_FOREGROUND, true),
                step(FocusHopStep.REVALIDATE_TARGET, true),
                step(FocusHopStep.REQUEST_FOREGROUND, true),
                step(FocusHopStep.SEND_KEY, false),
                step(FocusHopStep.RESTORE_FOREGROUND, true),
            ),
            report.steps,
        )
    }

    @Test
    fun `AC-5 does not throw, reports ERROR and still restores when the key send throws`() {
        control.sendKeyThrows = IllegalStateException("simulated SendInput failure")

        val report = plan().execute(target, key)

        assertEquals(DeliveryResult.ERROR, report.result)
        assertEquals(originalHwnd, control.foreground)
        assertTrue(report.restored)
        assertTrue(report.steps.contains(step(FocusHopStep.SEND_KEY, false)))
    }

    // --- restore fails -----------------------------------------------------------

    @Test
    fun `AC-6 reports a failed restore in the step log`() {
        control.refusedHandles += originalHwnd

        val report = plan().execute(target, key)

        assertFalse(report.restored)
        assertEquals(step(FocusHopStep.RESTORE_FOREGROUND, false), report.steps.last())
    }

    @Test
    fun `AC-5 keeps API_CALL_SUCCEEDED and sends the key once when only the restore fails`() {
        control.refusedHandles += originalHwnd

        val report = plan().execute(target, key)

        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, report.result)
        assertEquals(listOf(key), control.sentKeys.map { it.key })
    }

    @Test
    fun `AC-6 reports restore failed when the restore request is accepted but the original is not foreground`() {
        control.requestsLieFor += originalHwnd

        val report = plan().execute(target, key)

        assertFalse(report.restored)
        assertEquals(step(FocusHopStep.RESTORE_FOREGROUND, false), report.steps.last())
    }

    // --- elapsed time (AC-6) -----------------------------------------------------

    @Test
    fun `AC-6 measures elapsed ms from requesting foreground to restoring it with the injected clock`() {
        // request target +10, send +5, restore request +10
        val report = plan().execute(target, key)

        assertEquals(25L, report.elapsedMillis)
    }

    @Test
    fun `AC-6 elapsed time excludes time spent before the foreground request`() {
        // Revalidation (step b) takes 1000 ms on the fake clock; it is before (c).
        val slowWindows = object : WindowSystem by windows {
            override fun isWindow(windowHandle: Long): Boolean {
                control.now += 1_000L
                return windows.isWindow(windowHandle)
            }
        }

        val report = plan(slowWindows).execute(target, key)

        assertEquals(25L, report.elapsedMillis)
    }

    @Test
    fun `AC-6 measures elapsed ms when the foreground request is refused`() {
        control.refusedHandles += targetHwnd
        // request target +10 (refused), restore request +10
        val report = plan().execute(target, key)

        assertEquals(20L, report.elapsedMillis)
    }

    @Test
    fun `AC-6 measures elapsed ms even when the restore fails`() {
        control.refusedHandles += originalHwnd

        val report = plan().execute(target, key)

        assertEquals(25L, report.elapsedMillis)
    }
}
