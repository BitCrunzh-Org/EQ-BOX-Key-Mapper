package core

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * T-2 / AC-2: one listed top-level window with PID, process start time, HWND,
 * window title, visible flag and foreground flag (spec.md AC-2, plan.md).
 *
 * Assumed API (plan.md gives the fields, not the exact shape):
 * `data class WindowInfo(processId: Int, processStartTime: Long,
 *  windowHandle: Long, windowTitle: String, visible: Boolean,
 *  foreground: Boolean)` in package `core`. Property names for PID, start
 * time, HWND and title match `EqInstance` from technical design §6.
 * Constructed with named arguments so parameter order is not assumed.
 */
class WindowInfoTest {

    private fun window(
        processId: Int = 4242,
        processStartTime: Long = 133_000_000_000_000_000L,
        windowHandle: Long = 0x000A_0B0CL,
        windowTitle: String = "EverQuest",
        visible: Boolean = true,
        foreground: Boolean = false,
    ) = WindowInfo(
        processId = processId,
        processStartTime = processStartTime,
        windowHandle = windowHandle,
        windowTitle = windowTitle,
        visible = visible,
        foreground = foreground,
    )

    @Test
    fun `AC-2 WindowInfo exposes PID, start time, HWND, title, visible and foreground`() {
        val w = window(visible = true, foreground = true)
        assertEquals(4242, w.processId)
        assertEquals(133_000_000_000_000_000L, w.processStartTime)
        assertEquals(0x000A_0B0CL, w.windowHandle)
        assertEquals("EverQuest", w.windowTitle)
        assertTrue(w.visible)
        assertTrue(w.foreground)
    }

    @Test
    fun `AC-2 WindowInfo records hidden background windows`() {
        val w = window(visible = false, foreground = false)
        assertFalse(w.visible)
        assertFalse(w.foreground)
    }

    @Test
    fun `AC-2 WindowInfo allows an empty window title`() {
        assertEquals("", window(windowTitle = "").windowTitle)
    }

    @Test
    fun `AC-2 WindowInfo supports 64-bit HWND values`() {
        val big = 0x7FFF_FFFF_0000_1234L
        assertEquals(big, window(windowHandle = big).windowHandle)
    }

    @Test
    fun `AC-2 WindowInfo with identical fields are equal`() {
        assertEquals(window(), window())
        assertEquals(window().hashCode(), window().hashCode())
    }

    @Test
    fun `AC-2 same HWND in a restarted process is a different window`() {
        assertNotEquals(window(processStartTime = 1_000L), window(processStartTime = 2_000L))
    }

    @Test
    fun `AC-2 same HWND under a different PID is a different window`() {
        assertNotEquals(window(processId = 100), window(processId = 200))
    }

    @Test
    fun `AC-2 all windows of one process are kept, not only the first`() {
        val windows = listOf(
            window(windowHandle = 0x10L, windowTitle = "", visible = false),
            window(windowHandle = 0x20L, windowTitle = "EverQuest", visible = true),
            window(windowHandle = 0x30L, windowTitle = "EQ Patcher", visible = true),
        )
        assertEquals(3, windows.toSet().size)
        assertEquals(setOf(0x10L, 0x20L, 0x30L), windows.map { it.windowHandle }.toSet())
    }
}
