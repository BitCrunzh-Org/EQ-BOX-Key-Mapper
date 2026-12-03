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
 * 002 T-2 / AC-4, AC-8, AC-9: `post-char` posts `WM_KEYDOWN`, `WM_CHAR('1')`,
 * `WM_KEYUP` to the target window with `PostMessage` only.
 *
 * Runs on any OS against [RecordingKeyMessageApi].
 *
 * Assumed API (package `platform.windows`):
 * ```
 * class PostCharKeySender(api: KeyMessageApi = JnaKeyMessageApi()) : BackgroundKeySender
 * ```
 *
 * Contract chosen for T-2:
 *  - Sequence on success, all to the target HWND:
 *    1. WM_KEYDOWN (0x0100) wParam=vk, lParam=KeyMessageParams.keyDownLParam(scan)
 *    2. WM_CHAR    (0x0102) wParam=character code, lParam=KeyMessageParams.keyDownLParam(scan)
 *       (a WM_CHAR produced by TranslateMessage carries the key-down lParam)
 *    3. WM_KEYUP   (0x0101) wParam=vk, lParam=KeyMessageParams.keyUpLParam(scan)
 *  - Character: digit keys VK 0x30..0x39 map to the same digit character
 *    ('1' = 0x31). Any other key has no defined character in this spike ->
 *    nothing posted, UNSUPPORTED_INPUT_METHOD.
 *  - Scan code 0 / wider than 8 bits -> nothing posted, UNSUPPORTED_INPUT_METHOD.
 *  - HWND 0 or HWND_BROADCAST -> nothing posted, TARGET_NOT_FOUND.
 *  - All accepted -> API_CALL_SUCCEEDED; any rejected/throwing post -> ERROR,
 *    never thrown, no retry, never another window.
 */
class PostCharKeySenderTest {

    private val wmKeyDown = 0x0100
    private val wmKeyUp = 0x0101
    private val wmChar = 0x0102

    private val vk1 = VirtualKey(0x31)
    private val hwnd = 0x0002_04A6L

    private val target = EqInstance(
        processId = 4242,
        processStartTime = 133_000_000_000_000_000L,
        windowHandle = hwnd,
        windowTitle = "EverQuest",
        executablePath = null,
    )

    private val api = RecordingKeyMessageApi(mutableMapOf(0x31 to 0x02))
    private val sender: BackgroundKeySender = PostCharKeySender(api)

    private fun messages() = api.posted.map { it.message }

    // --- Happy path: AC-4 --------------------------------------------------

    @Test
    fun `AC-4 key 1 posts exactly WM_KEYDOWN, WM_CHAR, WM_KEYUP in that order`() {
        sender.sendKey(target, vk1)
        assertEquals(listOf(wmKeyDown, wmChar, wmKeyUp), messages())
    }

    @Test
    fun `AC-4 WM_CHAR carries the character 1`() {
        sender.sendKey(target, vk1)
        assertEquals('1'.code.toLong(), api.posted.single { it.message == wmChar }.wParam)
    }

    @Test
    fun `AC-4 full message sequence with wParam and lParam`() {
        sender.sendKey(target, vk1)
        assertEquals(
            listOf(
                RecordingKeyMessageApi.Posted(hwnd, wmKeyDown, 0x31L, 0x0002_0001L),
                RecordingKeyMessageApi.Posted(hwnd, wmChar, 0x31L, 0x0002_0001L),
                RecordingKeyMessageApi.Posted(hwnd, wmKeyUp, 0x31L, 0xC002_0001L),
            ),
            api.posted,
        )
    }

    @Test
    fun `AC-4 lParams use the scan code MapVirtualKey reports for the layout`() {
        api.scanCodes[0x31] = 0x29
        sender.sendKey(target, vk1)
        assertEquals(
            listOf(KeyMessageParams.keyDownLParam(0x29), KeyMessageParams.keyDownLParam(0x29), KeyMessageParams.keyUpLParam(0x29)),
            api.posted.map { it.lParam },
        )
    }

    @Test
    fun `AC-4 another digit key posts its own digit character`() {
        api.scanCodes[0x32] = 0x03
        sender.sendKey(target, VirtualKey(0x32))
        assertEquals('2'.code.toLong(), api.posted.single { it.message == wmChar }.wParam)
    }

    @Test
    fun `AC-8 all posts accepted is reported as API_CALL_SUCCEEDED`() {
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, sender.sendKey(target, vk1))
    }

    @Test
    fun `AC-4 sending twice posts two independent sequences`() {
        sender.sendKey(target, vk1)
        sender.sendKey(target, vk1)
        assertEquals(listOf(wmKeyDown, wmChar, wmKeyUp, wmKeyDown, wmChar, wmKeyUp), messages())
    }

    // --- Invalid input ------------------------------------------------------

    @Test
    fun `AC-4 key without a defined character posts nothing and is UNSUPPORTED_INPUT_METHOD`() {
        api.scanCodes[0x70] = 0x3B // F1
        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, sender.sendKey(target, VirtualKey(0x70)))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-4 scan code 0 posts nothing and is UNSUPPORTED_INPUT_METHOD`() {
        api.scanCodes.remove(0x31)
        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, sender.sendKey(target, vk1))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-4 scan code wider than 8 bits posts nothing and is UNSUPPORTED_INPUT_METHOD`() {
        api.scanCodes[0x31] = 0xE01D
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
    fun `AC-4 window handle 0 posts nothing and is TARGET_NOT_FOUND`() {
        assertEquals(DeliveryResult.TARGET_NOT_FOUND, sender.sendKey(target.copy(windowHandle = 0L), vk1))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-4 HWND_BROADCAST posts nothing and is TARGET_NOT_FOUND`() {
        assertEquals(DeliveryResult.TARGET_NOT_FOUND, sender.sendKey(target.copy(windowHandle = 0xFFFFL), vk1))
        assertEquals(emptyList(), api.posted)
    }

    // --- Post failures: AC-8 ----------------------------------------------

    @Test
    fun `AC-8 rejected key-down is ERROR and nothing else is posted`() {
        api.postResults[wmKeyDown] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertEquals(listOf(wmKeyDown), messages())
    }

    @Test
    fun `AC-8 rejected WM_CHAR is ERROR`() {
        api.postResults[wmChar] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
    }

    @Test
    fun `AC-8 rejected key-up is ERROR`() {
        api.postResults[wmKeyUp] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
    }

    @Test
    fun `AC-8 exception while posting WM_CHAR is ERROR and not thrown`() {
        api.throwOn += wmChar
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
    }

    @Test
    fun `AC-8 a failure is not retried and never redirects to another window`() {
        api.postResults[wmChar] = false
        sender.sendKey(target, vk1)
        assertEquals(1, messages().count { it == wmChar }, "WM_CHAR retried: ${messages()}")
        assertTrue(api.posted.all { it.windowHandle == hwnd }, "${api.posted}")
    }
}
