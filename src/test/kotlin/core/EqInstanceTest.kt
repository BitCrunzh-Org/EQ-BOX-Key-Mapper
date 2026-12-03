package core

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/**
 * T-2 / AC-2: domain data for an EQ instance. Shape follows technical design
 * §6 (`EqInstance(processId, processStartTime, windowHandle, windowTitle,
 * executablePath)`). Identity is PID + process start time, never HWND alone
 * (§4.1, CLAUDE.md).
 *
 * Constructed with named arguments so parameter order is not assumed.
 */
class EqInstanceTest {

    private fun instance(
        processId: Int = 4242,
        processStartTime: Long = 133_000_000_000_000_000L,
        windowHandle: Long = 0x000A_0B0CL,
        windowTitle: String = "EverQuest",
        executablePath: String? = "C:\\EverQuest\\eqgame.exe",
    ) = EqInstance(
        processId = processId,
        processStartTime = processStartTime,
        windowHandle = windowHandle,
        windowTitle = windowTitle,
        executablePath = executablePath,
    )

    @Test
    fun `AC-2 EqInstance exposes PID, process start time, HWND and window title`() {
        val i = instance()
        assertEquals(4242, i.processId)
        assertEquals(133_000_000_000_000_000L, i.processStartTime)
        assertEquals(0x000A_0B0CL, i.windowHandle)
        assertEquals("EverQuest", i.windowTitle)
        assertEquals("C:\\EverQuest\\eqgame.exe", i.executablePath)
    }

    @Test
    fun `AC-2 EqInstance allows an inaccessible executable path`() {
        assertNull(instance(executablePath = null).executablePath)
    }

    @Test
    fun `AC-2 EqInstance allows an empty window title`() {
        assertEquals("", instance(windowTitle = "").windowTitle)
    }

    @Test
    fun `AC-2 EqInstance supports 64-bit HWND values`() {
        val big = 0x7FFF_FFFF_0000_1234L
        assertEquals(big, instance(windowHandle = big).windowHandle)
    }

    @Test
    fun `AC-2 EqInstance with identical fields are equal`() {
        assertEquals(instance(), instance())
        assertEquals(instance().hashCode(), instance().hashCode())
    }

    @Test
    fun `AC-2 same HWND in a restarted process is a different instance`() {
        // HWND (and even PID) values can be reused; start time tells them apart.
        val before = instance(processStartTime = 1_000L)
        val after = instance(processStartTime = 2_000L)
        assertNotEquals(before, after)
    }

    @Test
    fun `AC-2 same HWND under a different PID is a different instance`() {
        assertNotEquals(instance(processId = 100), instance(processId = 200))
    }

    @Test
    fun `AC-2 two windows of the same process are distinct instances`() {
        val a = instance(windowHandle = 0x10L, windowTitle = "EverQuest")
        val b = instance(windowHandle = 0x20L, windowTitle = "")
        assertNotEquals(a, b)
        assertEquals(2, setOf(a, b).size)
    }
}
