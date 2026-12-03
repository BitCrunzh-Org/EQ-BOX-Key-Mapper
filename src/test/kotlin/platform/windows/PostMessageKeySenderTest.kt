package platform.windows

import core.DeliveryResult
import core.EqInstance
import core.TargetValidator
import core.VirtualKey
import org.junit.jupiter.api.Test
import platform.BackgroundKeySender
import platform.FakeWindowSystem
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * T-6 / AC-5, AC-7: `PostMessageKeySender` posts `WM_KEYDOWN` then `WM_KEYUP`
 * for the requested virtual key to the target HWND, with `lParam` built from
 * the scan code returned by `MapVirtualKey` (repeat count 1, transition bits
 * set for key-up). It uses `PostMessage` only: it never calls `SendInput` and
 * never changes the foreground window (spec.md AC-5, AC-7; technical design
 * §3, §4.4, §6).
 *
 * These run on any OS against a recording fake of the Win32 seam.
 *
 * Assumed API:
 * ```
 * // package platform (no JNA)
 * interface BackgroundKeySender {
 *     fun sendKey(instance: EqInstance, key: VirtualKey): DeliveryResult
 * }
 *
 * // package platform.windows
 * interface KeyMessageApi {
 *     // MapVirtualKeyW(virtualKeyCode, MAPVK_VK_TO_VSC); 0 = no translation.
 *     fun mapVirtualKeyToScanCode(virtualKeyCode: Int): Int
 *     // PostMessageW(hwnd, message, WPARAM(wParam), LPARAM(lParam)); true if
 *     // the API returned non-zero. lParam is the zero-extended unsigned 32-bit
 *     // value from core.KeyMessageParams.
 *     fun postMessage(windowHandle: Long, message: Int, wParam: Long, lParam: Long): Boolean
 * }
 * class JnaKeyMessageApi : KeyMessageApi
 * class PostMessageKeySender(api: KeyMessageApi = JnaKeyMessageApi()) : BackgroundKeySender
 * ```
 *
 * Result mapping chosen for T-6:
 *  - both posts return true -> `API_CALL_SUCCEEDED` (the API accepted the
 *    calls; not proof that EQ acted on the key, AC-6).
 *  - `MapVirtualKey` returns 0 (no translation on the active layout) or a
 *    value that does not fit the 8-bit scan-code field -> nothing is posted,
 *    `UNSUPPORTED_INPUT_METHOD`. Rationale: this is not an API failure, the
 *    key simply cannot be expressed as a keystroke message with a real scan
 *    code; posting scan code 0 would be a malformed message.
 *  - key-down post fails -> `ERROR`, key-up is not posted (a lone key-up for
 *    a key the window never saw pressed is meaningless), no retry.
 *  - key-down succeeds, key-up post fails -> `ERROR`, no retry.
 *  - any exception from the native seam -> `ERROR`, not rethrown.
 *  - window handle 0 (would post to the calling thread's queue) or
 *    `HWND_BROADCAST` 0xFFFF (would reach every top-level window, including
 *    the foreground one) -> nothing is posted, `TARGET_NOT_FOUND`.
 *  - no fallback to any other delivery mechanism in any failure case (§4.4).
 */
class PostMessageKeySenderTest {

    private val wmKeyDown = 0x0100
    private val wmKeyUp = 0x0101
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
    private val sender: BackgroundKeySender = PostMessageKeySender(api)

    private fun messages() = api.posted.map { it.message }

    // --- Happy path: AC-5 --------------------------------------------------

    @Test
    fun `AC-5 key 1 posts exactly WM_KEYDOWN then WM_KEYUP`() {
        sender.sendKey(target, vk1)
        assertEquals(listOf(wmKeyDown, wmKeyUp), messages())
    }

    @Test
    fun `AC-5 both messages go to the target HWND`() {
        sender.sendKey(target, vk1)
        assertEquals(listOf(hwnd, hwnd), api.posted.map { it.windowHandle })
    }

    @Test
    fun `AC-5 wParam of both messages is virtual key 0x31`() {
        sender.sendKey(target, vk1)
        assertEquals(listOf(0x31L, 0x31L), api.posted.map { it.wParam })
    }

    @Test
    fun `AC-5 key-down lParam is 0x00020001 for scan code 0x02 from MapVirtualKey`() {
        sender.sendKey(target, vk1)
        assertEquals(0x0002_0001L, api.posted[0].lParam)
    }

    @Test
    fun `AC-5 key-up lParam is zero-extended 0xC0020001 for scan code 0x02`() {
        sender.sendKey(target, vk1)
        val up = api.posted[1].lParam
        assertEquals(0xC002_0001L, up)
        assertTrue(up > 0, "key-up lParam must be passed zero-extended, not sign-extended: $up")
    }

    @Test
    fun `AC-5 lParam uses the scan code MapVirtualKey reports for the layout`() {
        // A non-US layout may map VK 0x31 to a different scan code; it must be used as reported.
        api.scanCodes[0x31] = 0x29
        sender.sendKey(target, vk1)
        assertEquals(listOf(0x0029_0001L, 0xC029_0001L), api.posted.map { it.lParam })
    }

    @Test
    fun `AC-5 lParams match core KeyMessageParams for the looked-up scan code`() {
        sender.sendKey(target, vk1)
        assertEquals(
            listOf(core.KeyMessageParams.keyDownLParam(0x02), core.KeyMessageParams.keyUpLParam(0x02)),
            api.posted.map { it.lParam },
        )
    }

    @Test
    fun `AC-5 another virtual key is looked up and sent with its own code and scan code`() {
        api.scanCodes[0x41] = 0x1E // 'A'
        sender.sendKey(target, VirtualKey(0x41))
        assertEquals(
            listOf(
                RecordingKeyMessageApi.Posted(hwnd, wmKeyDown, 0x41L, 0x001E_0001L),
                RecordingKeyMessageApi.Posted(hwnd, wmKeyUp, 0x41L, 0xC01E_0001L),
            ),
            api.posted,
        )
    }

    @Test
    fun `AC-5 successful posts are reported as API_CALL_SUCCEEDED`() {
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, sender.sendKey(target, vk1))
    }

    @Test
    fun `AC-5 sending twice posts two independent down-up pairs`() {
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, sender.sendKey(target, vk1))
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, sender.sendKey(target, vk1))
        assertEquals(listOf(wmKeyDown, wmKeyUp, wmKeyDown, wmKeyUp), messages())
        assertEquals(listOf(0x0002_0001L, 0xC002_0001L, 0x0002_0001L, 0xC002_0001L), api.posted.map { it.lParam })
    }

    // --- Scan-code lookup failure -----------------------------------------

    @Test
    fun `AC-5 scan code 0 from MapVirtualKey posts nothing and is UNSUPPORTED_INPUT_METHOD`() {
        api.scanCodes.remove(0x31)
        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, sender.sendKey(target, vk1))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-5 scan code wider than 8 bits from MapVirtualKey posts nothing and is UNSUPPORTED_INPUT_METHOD`() {
        api.scanCodes[0x31] = 0xE01D
        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, sender.sendKey(target, vk1))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-5 exception from MapVirtualKey is reported as ERROR and nothing is posted`() {
        api.mapThrows = IllegalStateException("simulated native failure")
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertEquals(emptyList(), api.posted)
    }

    // --- PostMessage failure: AC-5, AC-7 (no fallback) --------------------

    @Test
    fun `AC-5 failed key-down post is ERROR and key-up is not posted`() {
        api.postResults[wmKeyDown] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertEquals(listOf(wmKeyDown), messages())
    }

    @Test
    fun `AC-5 failed key-up post after successful key-down is ERROR`() {
        api.postResults[wmKeyUp] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertEquals(listOf(wmKeyDown, wmKeyUp), messages())
    }

    @Test
    fun `AC-5 exception while posting key-down is ERROR, not thrown, and key-up is not posted`() {
        api.throwOn += wmKeyDown
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertEquals(listOf(wmKeyDown), messages())
    }

    @Test
    fun `AC-5 exception while posting key-up is ERROR, not thrown`() {
        api.throwOn += wmKeyUp
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertEquals(listOf(wmKeyDown, wmKeyUp), messages())
    }

    @Test
    fun `AC-7 failed post is not retried and no other delivery is attempted`() {
        // Technical design §4.4: no silent fallback. The only delivery path is the
        // PostMessage seam; a failure must not lead to a second attempt of any kind.
        api.postResults[wmKeyDown] = false
        api.postResults[wmKeyUp] = false
        sender.sendKey(target, vk1)
        assertEquals(1, api.posted.size, "Posted after failure: ${api.posted}")
    }

    @Test
    fun `AC-7 failed post to the target never redirects to another window`() {
        api.postResults[wmKeyDown] = false
        sender.sendKey(target, vk1)
        assertTrue(api.posted.all { it.windowHandle == hwnd }, "${api.posted}")
    }

    // --- Invalid handles: AC-7 (must not reach other windows) -------------

    @Test
    fun `AC-7 window handle 0 posts nothing and is TARGET_NOT_FOUND`() {
        // PostMessage(NULL, ...) posts to the calling thread's own queue, not to EQ.
        val result = sender.sendKey(target.copy(windowHandle = 0L), vk1)
        assertEquals(DeliveryResult.TARGET_NOT_FOUND, result)
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-7 HWND_BROADCAST posts nothing and is TARGET_NOT_FOUND`() {
        // HWND_BROADCAST would deliver the key to every top-level window, including the foreground one.
        val result = sender.sendKey(target.copy(windowHandle = 0xFFFFL), vk1)
        assertEquals(DeliveryResult.TARGET_NOT_FOUND, result)
        assertEquals(emptyList(), api.posted)
    }

    // --- Composition with revalidation (AC-4 support) ---------------------

    @Test
    fun `AC-5 a still-valid target sent through TargetValidator gets the down-up pair`() {
        val windows = FakeWindowSystem().apply { addWindow(hwnd, target.processId, target.processStartTime) }
        val result = TargetValidator(windows).sendIfStillValid(target) { sender.sendKey(it, vk1) }
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, result)
        assertEquals(listOf(wmKeyDown, wmKeyUp), messages())
    }

    @Test
    fun `AC-4 a restarted target sent through TargetValidator posts nothing`() {
        val windows = FakeWindowSystem().apply { addWindow(hwnd, target.processId, target.processStartTime + 1) }
        val result = TargetValidator(windows).sendIfStillValid(target) { sender.sendKey(it, vk1) }
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, result)
        assertEquals(emptyList(), api.posted)
    }
}
