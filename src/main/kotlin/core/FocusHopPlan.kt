package core

import platform.ForegroundControl

/** Steps of a focus hop, in order (spec 002 AC-5 a-e). */
enum class FocusHopStep {
    /** AC-5 (a): remember the current foreground window. */
    REMEMBER_FOREGROUND,

    /** AC-5 (b): revalidate the target (PID + start time + HWND). */
    REVALIDATE_TARGET,

    /** AC-5 (c): succeeded = request accepted AND target confirmed foreground. */
    REQUEST_FOREGROUND,

    /** AC-5 (d): key-down/key-up through the system input path. */
    SEND_KEY,

    /** AC-5 (e): succeeded = request accepted AND original confirmed foreground. */
    RESTORE_FOREGROUND,
}

/** One logged step and its API result (AC-6). */
data class FocusHopStepResult(val step: FocusHopStep, val succeeded: Boolean)

/** Everything AC-6 asks the focus hop to log. */
data class FocusHopReport(
    /** Always [DeliveryMethod.FOCUS_HOP]. */
    val method: DeliveryMethod,
    val result: DeliveryResult,
    /** The steps that ran, in order. */
    val steps: List<FocusHopStepResult>,
    /** Whether the original foreground window was confirmed foreground again. */
    val restored: Boolean,
    /** From just before step (c) to just after step (e); null if (c) never ran. */
    val elapsedMillis: Long?,
)

/**
 * Pure step sequence and decision logic of the focus hop (spec 002 AC-5,
 * AC-6; plan.md). The key is sent only if the target is confirmed foreground;
 * once a foreground request has been made, restoring the remembered window is
 * always attempted. A failed restore does not change the delivery result; it
 * is reported via [FocusHopReport.restored].
 */
class FocusHopPlan(
    private val foreground: ForegroundControl,
    private val validator: TargetValidator,
    private val nowMillis: () -> Long,
) {

    /** Runs the focus hop for [key] on [target]. Never throws. */
    fun execute(target: EqInstance, key: VirtualKey): FocusHopReport {
        val steps = mutableListOf<FocusHopStepResult>()
        fun record(step: FocusHopStep, ok: Boolean) = ok.also { steps += FocusHopStepResult(step, it) }

        // (a)
        val original = runCatching { foreground.foregroundWindow() }.getOrNull()
        record(FocusHopStep.REMEMBER_FOREGROUND, original != null)

        // (b)
        val valid = runCatching { validator.isStillValid(target) }.getOrDefault(false)
        if (!record(FocusHopStep.REVALIDATE_TARGET, valid)) {
            return report(DeliveryResult.TARGET_NO_LONGER_VALID, steps, restored = false, elapsedMillis = null)
        }

        // (c)
        val start = nowMillis()
        val targetForeground = record(FocusHopStep.REQUEST_FOREGROUND, makeForeground(target.windowHandle))

        // (d) only while the target is confirmed foreground; (f) otherwise.
        val result = if (targetForeground) {
            val sent = runCatching { foreground.sendKeyViaSystemInput(key) }.getOrDefault(false)
            if (record(FocusHopStep.SEND_KEY, sent)) DeliveryResult.API_CALL_SUCCEEDED else DeliveryResult.ERROR
        } else {
            DeliveryResult.UNSUPPORTED_INPUT_METHOD
        }

        // (e) always attempted once (c) ran.
        val restored = record(FocusHopStep.RESTORE_FOREGROUND, original != null && makeForeground(original))
        val elapsed = nowMillis() - start

        return report(result, steps, restored, elapsed)
    }

    /** Request accepted AND Windows reports [windowHandle] as foreground afterwards. */
    private fun makeForeground(windowHandle: Long): Boolean = runCatching {
        foreground.requestForeground(windowHandle) && foreground.foregroundWindow() == windowHandle
    }.getOrDefault(false)

    private fun report(
        result: DeliveryResult,
        steps: List<FocusHopStepResult>,
        restored: Boolean,
        elapsedMillis: Long?,
    ) = FocusHopReport(DeliveryMethod.FOCUS_HOP, result, steps.toList(), restored, elapsedMillis)
}
