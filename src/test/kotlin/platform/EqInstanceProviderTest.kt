package platform

import core.EqInstance
import core.EqProcess
import core.WindowInfo
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * T-5 / AC-2: the `EqInstanceProvider` interface (technical design §6, plan.md).
 *
 * Assumed API (package `platform`, no JNA):
 * ```
 * interface EqInstanceProvider {
 *     /** Every matching process with all its top-level windows (AC-1, AC-2). */
 *     fun findProcesses(): List<EqProcess>
 *     /** One EqInstance per top-level window; default derives from findProcesses(). */
 *     fun findInstances(): List<EqInstance> = InstanceDiscovery.instances(findProcesses())
 * }
 * ```
 * `findInstances` has a default implementation so callers that only need
 * targets (design §6) and the AC-2 listing see the same data.
 */
class EqInstanceProviderTest {

    private class FakeProvider(private val processes: List<EqProcess>) : EqInstanceProvider {
        override fun findProcesses(): List<EqProcess> = processes
    }

    private fun window(pid: Int, start: Long, hwnd: Long, title: String, visible: Boolean = true, fg: Boolean = false) =
        WindowInfo(
            processId = pid,
            processStartTime = start,
            windowHandle = hwnd,
            windowTitle = title,
            visible = visible,
            foreground = fg,
        )

    @Test
    fun `AC-2 findInstances returns one instance per window of every process from findProcesses`() {
        val provider = FakeProvider(
            listOf(
                EqProcess(
                    processId = 100,
                    processStartTime = 11L,
                    executableName = "eqgame.exe",
                    executablePath = "C:\\EQ\\eqgame.exe",
                    windows = listOf(window(100, 11L, 0x10, "first"), window(100, 11L, 0x11, "second", fg = true)),
                ),
                EqProcess(
                    processId = 200,
                    processStartTime = 22L,
                    executableName = "eqgame.exe",
                    executablePath = null,
                    windows = listOf(window(200, 22L, 0x20, "other", visible = false)),
                ),
            ),
        )

        assertEquals(
            setOf(
                EqInstance(100, 11L, 0x10, "first", "C:\\EQ\\eqgame.exe"),
                EqInstance(100, 11L, 0x11, "second", "C:\\EQ\\eqgame.exe"),
                EqInstance(200, 22L, 0x20, "other", null),
            ),
            provider.findInstances().toSet(),
        )
        assertEquals(3, provider.findInstances().size)
    }

    @Test
    fun `AC-1 findInstances is empty when no EQ process is running`() {
        assertTrue(FakeProvider(emptyList()).findInstances().isEmpty())
    }
}
