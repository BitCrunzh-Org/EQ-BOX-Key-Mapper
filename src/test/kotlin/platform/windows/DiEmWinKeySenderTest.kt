package platform.windows

import core.DeliveryResult
import core.EqInstance
import core.KeyMessageParams
import core.VirtualKey
import org.junit.jupiter.api.Test
import platform.BackgroundKeySender
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 002 T-2 / AC-3, AC-8, AC-9: `post-diemwin` posts the Phase 0 key pair to the
 * target process's `DIEmWin` window instead of its `EverQuest` window. With
 * no `DIEmWin` window in that process it reports `TARGET_NOT_FOUND` and
 * sends nothing.
 *
 * Runs on any OS against [RecordingKeyMessageApi] and [FakeTopLevelWindowApi].
 *
 * Assumed API (package `platform.windows`):
 * ```
 * // One top-level window as seen by EnumWindows.
 * data class TopLevelWindow(
 *     val windowHandle: Long,
 *     val processId: Int,      // GetWindowThreadProcessId
 *     val className: String,   // GetClassNameW
 *     val title: String,       // GetWindowTextW
 * )
 *
 * // Seam for top-level window enumeration; JNA only in the implementation.
 * interface TopLevelWindowApi {
 *     // Every top-level window on the desktop (hidden ones included).
 *     fun topLevelWindows(): List<TopLevelWindow>
 * }
 * class JnaTopLevelWindowApi : TopLevelWindowApi
 *
 * class DiEmWinKeySender(
 *     api: KeyMessageApi = JnaKeyMessageApi(),
 *     windows: TopLevelWindowApi = JnaTopLevelWindowApi(),
 * ) : BackgroundKeySender
 * ```
 *
 * Contract chosen for T-2:
 *  - The DIEmWin window is a top-level window whose processId equals the
 *    target's PID and whose class name OR title is exactly "DIEmWin".
 *    Windows of other processes are never used, even if named DIEmWin.
 *  - The lookup is done on every send (the window may be recreated).
 *  - Messages: WM_KEYDOWN / WM_KEYUP with the Phase 0 wParam/lParam, to the
 *    DIEmWin HWND only; nothing goes to the EverQuest HWND.
 *  - No DIEmWin window -> TARGET_NOT_FOUND, nothing posted.
 *  - Enumeration throws -> ERROR, not thrown, nothing posted.
 *  - Scan code 0 / > 8 bits -> UNSUPPORTED_INPUT_METHOD, nothing posted.
 *  - Rejected/throwing post -> ERROR, no retry, no fallback to the EverQuest
 *    window (that would silently become the `post` method, §4.4).
 *  - Several DIEmWin windows in one process: not specified, not tested.
 */
class DiEmWinKeySenderTest {

    private val wmKeyDown = 0x0100
    private val wmKeyUp = 0x0101
    private val vk1 = VirtualKey(0x31)

    private val pid = 4242
    private val eqHwnd = 0x0002_04A6L
    private val diHwnd = 0x0003_0B10L

    private val target = EqInstance(
        processId = pid,
        processStartTime = 133_000_000_000_000_000L,
        windowHandle = eqHwnd,
        windowTitle = "EverQuest",
        executablePath = null,
    )

    private val eqWindow = TopLevelWindow(eqHwnd, pid, className = "_EverQuestwndclass", title = "EverQuest")
    private val diWindow = TopLevelWindow(diHwnd, pid, className = "DIEmWin", title = "DIEmWin")

    private val api = RecordingKeyMessageApi(mutableMapOf(0x31 to 0x02))
    private val windows = FakeTopLevelWindowApi(
        mutableListOf(
            eqWindow,
            TopLevelWindow(0x0003_0C00L, pid, className = "MSCTFIME UI", title = "MSCTFIME UI"),
            TopLevelWindow(0x0003_0D00L, pid, className = "IME", title = "Default IME"),
            diWindow,
        ),
    )
    private val sender: BackgroundKeySender = DiEmWinKeySender(api, windows)

    private fun messages() = api.posted.map { it.message }

    // --- Happy path: AC-3 --------------------------------------------------

    @Test
    fun `AC-3 posts the Phase 0 key pair to the DIEmWin window`() {
        sender.sendKey(target, vk1)
        assertEquals(
            listOf(
                RecordingKeyMessageApi.Posted(diHwnd, wmKeyDown, 0x31L, KeyMessageParams.keyDownLParam(0x02)),
                RecordingKeyMessageApi.Posted(diHwnd, wmKeyUp, 0x31L, KeyMessageParams.keyUpLParam(0x02)),
            ),
            api.posted,
        )
    }

    @Test
    fun `AC-3 nothing is posted to the EverQuest window`() {
        sender.sendKey(target, vk1)
        assertTrue(api.posted.none { it.windowHandle == eqHwnd }, "${api.posted}")
    }

    @Test
    fun `AC-8 accepted posts to DIEmWin are reported as API_CALL_SUCCEEDED`() {
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, sender.sendKey(target, vk1))
    }

    @Test
    fun `AC-3 DIEmWin window is found by class name when the title differs`() {
        windows.windows.remove(diWindow)
        windows.windows += TopLevelWindow(diHwnd, pid, className = "DIEmWin", title = "")
        sender.sendKey(target, vk1)
        assertEquals(listOf(diHwnd, diHwnd), api.posted.map { it.windowHandle })
    }

    @Test
    fun `AC-3 DIEmWin window is found by title when the class name differs`() {
        windows.windows.remove(diWindow)
        windows.windows += TopLevelWindow(diHwnd, pid, className = "SomeOtherClass", title = "DIEmWin")
        sender.sendKey(target, vk1)
        assertEquals(listOf(diHwnd, diHwnd), api.posted.map { it.windowHandle })
    }

    @Test
    fun `AC-3 DIEmWin window listed before the EverQuest window is still the one used`() {
        windows.windows.clear()
        windows.windows += listOf(diWindow, eqWindow)
        sender.sendKey(target, vk1)
        assertEquals(listOf(diHwnd, diHwnd), api.posted.map { it.windowHandle })
    }

    @Test
    fun `AC-3 DIEmWin window of another process is never used`() {
        val otherDi = TopLevelWindow(0x0009_0000L, pid + 1, className = "DIEmWin", title = "DIEmWin")
        windows.windows.add(0, otherDi)
        sender.sendKey(target, vk1)
        assertTrue(api.posted.isNotEmpty())
        assertTrue(api.posted.all { it.windowHandle == diHwnd }, "${api.posted}")
    }

    @Test
    fun `AC-3 the DIEmWin window is looked up again on each send`() {
        sender.sendKey(target, vk1)
        val recreated = 0x0004_0001L
        windows.windows.remove(diWindow)
        windows.windows += TopLevelWindow(recreated, pid, className = "DIEmWin", title = "DIEmWin")
        api.posted.clear()
        sender.sendKey(target, vk1)
        assertEquals(listOf(recreated, recreated), api.posted.map { it.windowHandle })
    }

    @Test
    fun `AC-3 uses the scan code MapVirtualKey reports for the layout`() {
        api.scanCodes[0x31] = 0x29
        sender.sendKey(target, vk1)
        assertEquals(listOf(0x0029_0001L, 0xC029_0001L), api.posted.map { it.lParam })
    }

    // --- Missing DIEmWin: AC-3 ---------------------------------------------

    @Test
    fun `AC-3 process without a DIEmWin window reports TARGET_NOT_FOUND`() {
        windows.windows.remove(diWindow)
        assertEquals(DeliveryResult.TARGET_NOT_FOUND, sender.sendKey(target, vk1))
    }

    @Test
    fun `AC-3 process without a DIEmWin window sends nothing, not even to the EverQuest window`() {
        windows.windows.remove(diWindow)
        sender.sendKey(target, vk1)
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-3 DIEmWin only in another process reports TARGET_NOT_FOUND and sends nothing`() {
        windows.windows.remove(diWindow)
        windows.windows += TopLevelWindow(0x0009_0000L, pid + 1, className = "DIEmWin", title = "DIEmWin")
        assertEquals(DeliveryResult.TARGET_NOT_FOUND, sender.sendKey(target, vk1))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-3 a name that only contains DIEmWin is not a match`() {
        windows.windows.remove(diWindow)
        windows.windows += TopLevelWindow(diHwnd, pid, className = "DIEmWinX", title = "Not DIEmWin")
        assertEquals(DeliveryResult.TARGET_NOT_FOUND, sender.sendKey(target, vk1))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-3 no top-level windows at all reports TARGET_NOT_FOUND and sends nothing`() {
        windows.windows.clear()
        assertEquals(DeliveryResult.TARGET_NOT_FOUND, sender.sendKey(target, vk1))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-8 window enumeration failure is ERROR, not thrown, and nothing is posted`() {
        windows.throws = IllegalStateException("simulated EnumWindows failure")
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertEquals(emptyList(), api.posted)
    }

    // --- Scan code / post failures: AC-8 ------------------------------------

    @Test
    fun `AC-3 scan code 0 posts nothing and is UNSUPPORTED_INPUT_METHOD`() {
        api.scanCodes.remove(0x31)
        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, sender.sendKey(target, vk1))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-8 exception from MapVirtualKey is ERROR, not thrown, and nothing is posted`() {
        api.mapThrows = IllegalStateException("simulated native failure")
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-8 rejected key-down is ERROR and key-up is not posted`() {
        api.postResults[wmKeyDown] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertEquals(listOf(wmKeyDown), messages())
    }

    @Test
    fun `AC-8 rejected key-up is ERROR`() {
        api.postResults[wmKeyUp] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
    }

    @Test
    fun `AC-8 exception while posting is ERROR and not thrown`() {
        api.throwOn += wmKeyDown
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
    }

    @Test
    fun `AC-3 a failed post to DIEmWin never falls back to the EverQuest window`() {
        api.postResults[wmKeyDown] = false
        api.postResults[wmKeyUp] = false
        sender.sendKey(target, vk1)
        assertTrue(api.posted.none { it.windowHandle == eqHwnd }, "Fell back to EverQuest window: ${api.posted}")
        assertEquals(1, api.posted.size, "Retried after failure: ${api.posted}")
    }
}
