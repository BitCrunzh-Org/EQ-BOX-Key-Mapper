package platform.windows

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import platform.WindowSystem
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * T-5 / AC-2, AC-4 support, AC-8: smoke tests for the JNA [WindowSystem].
 *
 * Assumed API: `class JnaWindowSystem() : platform.WindowSystem` in
 * `platform.windows`.
 *
 * Process start time unit (to be stated in KDoc by the implementer): the
 * process creation time from `GetProcessTimes` as a raw Windows FILETIME,
 * i.e. 100-nanosecond intervals since 1601-01-01 UTC, read with
 * `PROCESS_QUERY_LIMITED_INFORMATION` only (AC-8, no admin rights needed).
 *
 * Windows only; skipped unless `-PincludeWindowsTests`.
 */
@Tag("windows")
class JnaWindowSystemTest {

    private val windowSystem: WindowSystem = JnaWindowSystem()
    private val currentPid = ProcessHandle.current().pid().toInt()

    /** FILETIME ticks between 1601-01-01 and 1970-01-01. */
    private val filetimeUnixEpochOffset = 116_444_736_000_000_000L

    @Test
    fun `AC-4 support a null HWND is not a window`() {
        assertFalse(windowSystem.isWindow(0L))
    }

    @Test
    fun `AC-4 support a bogus HWND is not a window and has no owning PID`() {
        val bogus = 0x7FFF_FFF0L
        assertFalse(windowSystem.isWindow(bogus))
        assertNull(windowSystem.windowProcessId(bogus))
    }

    @Test
    fun `AC-2 start time of the current process is readable without elevation`() {
        assertNotNull(windowSystem.processStartTime(currentPid))
    }

    @Test
    fun `AC-2 start time of the same process is stable across reads`() {
        val first = windowSystem.processStartTime(currentPid)
        val second = windowSystem.processStartTime(currentPid)
        assertNotNull(first)
        assertEquals(first, second)
    }

    @Test
    fun `AC-2 start time is a Windows FILETIME matching the JVM's own process start instant`() {
        val filetime = assertNotNull(windowSystem.processStartTime(currentPid))
        val expectedMillis = ProcessHandle.current().info().startInstant().orElseThrow().toEpochMilli()
        val actualMillis = (filetime - filetimeUnixEpochOffset) / 10_000L
        assertEquals(expectedMillis, actualMillis, "processStartTime must be FILETIME (100 ns since 1601 UTC)")
    }

    @Test
    fun `AC-4 support start time of a process that does not exist is null`() {
        assertNull(windowSystem.processStartTime(0x7FFF_FFFC))
    }

    @Test
    fun `AC-4 support HWNDs found for the current process report the current PID as owner`() {
        // The JVM may or may not own top-level windows; check whatever discovery finds.
        val exeName = currentExecutableName()
        val windows = JnaEqInstanceProvider(exeName).findProcesses()
            .filter { it.processId == currentPid }
            .flatMap { it.windows }
        for (w in windows) {
            assertTrue(windowSystem.isWindow(w.windowHandle), "Listed HWND ${w.windowHandle} is not a window")
            assertEquals(currentPid, windowSystem.windowProcessId(w.windowHandle))
        }
    }
}

/** File name of the running JVM executable, e.g. `java.exe`. */
internal fun currentExecutableName(): String =
    java.nio.file.Path.of(ProcessHandle.current().info().command().orElseThrow()).fileName.toString()
