package core

import org.junit.jupiter.api.Test
import platform.FakeWindowSystem
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * T-4 / AC-4: before sending, revalidate that the HWND still exists and still
 * belongs to the same PID + process start time. If not, report
 * `TARGET_NO_LONGER_VALID` and send nothing.
 *
 * Identity is PID + start time, never HWND alone and never
 * `EqInstance.equals()` (which also compares title and path) — §4.1, CLAUDE.md.
 *
 * Assumed API:
 * ```
 * // package platform (no JNA)
 * interface WindowSystem {
 *     fun isWindow(windowHandle: Long): Boolean          // IsWindow
 *     fun windowProcessId(windowHandle: Long): Int?      // GetWindowThreadProcessId; null if unknown
 *     fun processStartTime(processId: Int): Long?        // null if not running / unreadable
 * }
 * // package core
 * class TargetValidator(windowSystem: WindowSystem) {
 *     fun isStillValid(target: EqInstance): Boolean
 *     fun sendIfStillValid(target: EqInstance, send: (EqInstance) -> DeliveryResult): DeliveryResult
 * }
 * ```
 * `sendIfStillValid` calls `send` only when the target is still valid and
 * returns its result unchanged; otherwise it returns `TARGET_NO_LONGER_VALID`
 * without calling `send`.
 */
class TargetValidatorTest {

    private val pid = 4242
    private val startTime = 133_000_000_000_000_000L
    private val hwnd = 0x000A_0B0CL

    private val target = EqInstance(
        processId = pid,
        processStartTime = startTime,
        windowHandle = hwnd,
        windowTitle = "EverQuest",
        executablePath = "C:\\EverQuest\\eqgame.exe",
    )

    private val windows = FakeWindowSystem().apply { addWindow(hwnd, pid, startTime) }
    private val validator = TargetValidator(windows)

    /** Records every target the validator lets through to the sender. */
    private val sent = mutableListOf<EqInstance>()
    private fun recordingSender(result: DeliveryResult = DeliveryResult.API_CALL_SUCCEEDED) =
        { t: EqInstance -> sent += t; result }

    // --- still valid ---------------------------------------------------------

    @Test
    fun `AC-4 accepts an unchanged target`() {
        assertTrue(validator.isStillValid(target))
    }

    @Test
    fun `AC-4 sends to an unchanged target and returns the sender result`() {
        val result = validator.sendIfStillValid(target, recordingSender())
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, result)
        assertEquals(listOf(target), sent)
    }

    @Test
    fun `AC-4 passes through a failing sender result unchanged`() {
        val result = validator.sendIfStillValid(target, recordingSender(DeliveryResult.ERROR))
        assertEquals(DeliveryResult.ERROR, result)
    }

    @Test
    fun `AC-4 accepts a target whose window title changed`() {
        // Title is not identity; EqInstance.equals() must not be used.
        val renamed = target.copy(windowTitle = "EverQuest - Charname")
        assertTrue(validator.isStillValid(renamed))
    }

    @Test
    fun `AC-4 accepts a target whose executable path is unavailable`() {
        assertTrue(validator.isStillValid(target.copy(executablePath = null)))
    }

    @Test
    fun `AC-4 accepts a target when the process has other windows`() {
        windows.addWindow(0x0BADL, pid, startTime)
        assertTrue(validator.isStillValid(target))
    }

    // --- HWND gone ------------------------------------------------------------

    @Test
    fun `AC-4 rejects a target whose HWND no longer exists`() {
        windows.windowOwners.remove(hwnd)
        assertFalse(validator.isStillValid(target))
    }

    @Test
    fun `AC-4 reports TARGET_NO_LONGER_VALID and sends nothing when the HWND is gone`() {
        windows.windowOwners.remove(hwnd)
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, validator.sendIfStillValid(target, recordingSender()))
        assertTrue(sent.isEmpty(), "Nothing may be sent to a stale target")
    }

    // --- HWND reused by another process -----------------------------------------

    @Test
    fun `AC-4 rejects an HWND now owned by a different PID`() {
        windows.addWindow(hwnd, processId = 9999, processStartTime = startTime)
        assertFalse(validator.isStillValid(target))
    }

    @Test
    fun `AC-4 reports TARGET_NO_LONGER_VALID and sends nothing when the HWND belongs to another PID`() {
        windows.addWindow(hwnd, processId = 9999, processStartTime = startTime + 5)
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, validator.sendIfStillValid(target, recordingSender()))
        assertTrue(sent.isEmpty())
    }

    // --- PID reused (process restarted) -----------------------------------------

    @Test
    fun `AC-4 rejects HWND owned by a restarted process with the same PID`() {
        windows.processStartTimes[pid] = startTime + 1
        assertFalse(validator.isStillValid(target))
    }

    @Test
    fun `AC-4 reports TARGET_NO_LONGER_VALID and sends nothing for a restarted process`() {
        windows.processStartTimes[pid] = startTime + 10_000_000L
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, validator.sendIfStillValid(target, recordingSender()))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `AC-4 rejects a process start time that moved backwards`() {
        windows.processStartTimes[pid] = startTime - 1
        assertFalse(validator.isStillValid(target))
    }

    // --- process or owner unknown -----------------------------------------------

    @Test
    fun `AC-4 rejects a target whose process has exited`() {
        windows.processStartTimes.remove(pid)
        assertFalse(validator.isStillValid(target))
    }

    @Test
    fun `AC-4 reports TARGET_NO_LONGER_VALID and sends nothing when the process start time is unreadable`() {
        windows.processStartTimes.remove(pid)
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, validator.sendIfStillValid(target, recordingSender()))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `AC-4 rejects a window whose owning PID cannot be determined`() {
        // IsWindow says yes but the owner lookup fails: not provably the same target.
        val ownerUnknown = object : platform.WindowSystem {
            override fun isWindow(windowHandle: Long) = true
            override fun windowProcessId(windowHandle: Long): Int? = null
            override fun processStartTime(processId: Int): Long? = startTime
        }
        val v = TargetValidator(ownerUnknown)
        assertFalse(v.isStillValid(target))
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, v.sendIfStillValid(target, recordingSender()))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `AC-4 rejects a window that IsWindow reports as gone even if the owner lookup still answers`() {
        val destroyed = object : platform.WindowSystem {
            override fun isWindow(windowHandle: Long) = false
            override fun windowProcessId(windowHandle: Long): Int? = pid
            override fun processStartTime(processId: Int): Long? = startTime
        }
        val v = TargetValidator(destroyed)
        assertFalse(v.isStillValid(target))
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, v.sendIfStillValid(target, recordingSender()))
        assertTrue(sent.isEmpty())
    }

    // --- revalidation happens at send time, not at selection time ---------------

    @Test
    fun `AC-4 revalidates on every send so a target that goes stale later is caught`() {
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, validator.sendIfStillValid(target, recordingSender()))
        windows.processStartTimes[pid] = startTime + 1 // process restarted after the first send
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, validator.sendIfStillValid(target, recordingSender()))
        assertEquals(listOf(target), sent, "Only the first, valid send may reach the sender")
    }

    @Test
    fun `AC-4 does not report TARGET_NOT_FOUND for a stale target`() {
        windows.windowOwners.remove(hwnd)
        windows.processStartTimes.remove(pid)
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, validator.sendIfStillValid(target, recordingSender()))
    }
}
