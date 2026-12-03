package core

import platform.WindowSystem

/**
 * Revalidates a target immediately before sending (AC-4, technical design §4.1).
 *
 * A target is still valid only if its HWND exists and is owned by the same
 * PID, and that process has the same start time. Identity is compared field by
 * field, never via [EqInstance.equals] (title and path are not identity).
 */
class TargetValidator(private val windowSystem: WindowSystem) {

    fun isStillValid(target: EqInstance): Boolean {
        if (!windowSystem.isWindow(target.windowHandle)) return false
        val ownerPid = windowSystem.windowProcessId(target.windowHandle) ?: return false
        if (ownerPid != target.processId) return false
        val startTime = windowSystem.processStartTime(ownerPid) ?: return false
        return startTime == target.processStartTime
    }

    /**
     * Calls [send] only if [target] is still valid and returns its result
     * unchanged; otherwise returns [DeliveryResult.TARGET_NO_LONGER_VALID]
     * without sending anything.
     */
    fun sendIfStillValid(target: EqInstance, send: (EqInstance) -> DeliveryResult): DeliveryResult =
        if (isStillValid(target)) send(target) else DeliveryResult.TARGET_NO_LONGER_VALID
}
