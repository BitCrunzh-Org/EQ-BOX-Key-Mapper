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
 * 002 T-2 / AC-2, AC-8, AC-9: `post-activate` posts fake activation messages,
 * then the Phase 0 key pair, then the matching deactivation messages, all with
 * `PostMessage` to the target HWND. It never changes the real foreground
 * window: the only Win32 seam it gets is [KeyMessageApi] (post + scan-code
 * lookup), which has no way to change focus.
 *
 * Runs on any OS against [RecordingKeyMessageApi].
 *
 * Assumed API (package `platform.windows`):
 * ```
 * class PostActivateKeySender(api: KeyMessageApi = JnaKeyMessageApi()) : BackgroundKeySender
 * ```
 *
 * Message values (winuser.h): WM_ACTIVATEAPP 0x001C, WM_ACTIVATE 0x0006,
 * WM_SETFOCUS 0x0007, WM_KILLFOCUS 0x0008, WA_ACTIVE 1, WA_INACTIVE 0.
 *
 * Contract chosen for T-2:
 *  - Sequence on success, all to the target HWND:
 *    1. WM_ACTIVATEAPP wParam=1 (TRUE)
 *    2. WM_ACTIVATE    wParam=WA_ACTIVE (1)
 *    3. WM_SETFOCUS
 *    4. WM_KEYDOWN     wParam=vk, lParam=KeyMessageParams.keyDownLParam(scan)
 *    5. WM_KEYUP       wParam=vk, lParam=KeyMessageParams.keyUpLParam(scan)
 *    6-8. the matching deactivation messages: WM_KILLFOCUS,
 *       WM_ACTIVATE wParam=WA_INACTIVE (0), WM_ACTIVATEAPP wParam=0 (FALSE).
 *    The order of 6-8 is not asserted (the spec only says "matching"); the
 *    implementer may use mirror order or the order Windows itself uses.
 *    lParam of the activation/focus messages is not asserted (0 is expected).
 *  - All posts accepted -> API_CALL_SUCCEEDED (AC-8: not proof EQ acted).
 *  - Scan code 0 / wider than 8 bits -> nothing posted, UNSUPPORTED_INPUT_METHOD
 *    (same rule as Phase 0 `post`).
 *  - HWND 0 or HWND_BROADCAST (0xFFFF) -> nothing posted, TARGET_NOT_FOUND.
 *  - Any rejected or throwing post -> ERROR, never thrown, no retry.
 *  - An activation message rejected -> the key is not posted.
 *  - Once the activation messages were posted, a key failure still posts the
 *    deactivation messages so the client is not left in a faked active state.
 */
class PostActivateKeySenderTest {

    private val wmActivateApp = 0x001C
    private val wmActivate = 0x0006
    private val wmSetFocus = 0x0007
    private val wmKillFocus = 0x0008
    private val wmKeyDown = 0x0100
    private val wmKeyUp = 0x0101
    private val waActive = 1L
    private val waInactive = 0L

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
    private val sender: BackgroundKeySender = PostActivateKeySender(api)

    private fun messages() = api.posted.map { it.message }
    private fun messageAndWParam() = api.posted.map { it.message to it.wParam }

    // --- Happy path: AC-2 --------------------------------------------------

    @Test
    fun `AC-2 posts activation messages first, in order ACTIVATEAPP, ACTIVATE, SETFOCUS`() {
        sender.sendKey(target, vk1)
        assertEquals(listOf(wmActivateApp, wmActivate, wmSetFocus), messages().take(3))
    }

    @Test
    fun `AC-2 WM_ACTIVATEAPP carries TRUE and WM_ACTIVATE carries WA_ACTIVE`() {
        sender.sendKey(target, vk1)
        assertEquals(listOf(wmActivateApp to 1L, wmActivate to waActive), messageAndWParam().take(2))
    }

    @Test
    fun `AC-2 key-down and key-up follow the activation messages as the Phase 0 pair`() {
        sender.sendKey(target, vk1)
        assertEquals(
            listOf(
                RecordingKeyMessageApi.Posted(hwnd, wmKeyDown, 0x31L, KeyMessageParams.keyDownLParam(0x02)),
                RecordingKeyMessageApi.Posted(hwnd, wmKeyUp, 0x31L, KeyMessageParams.keyUpLParam(0x02)),
            ),
            api.posted.subList(3, 5),
        )
    }

    @Test
    fun `AC-2 key-up lParam is passed zero-extended`() {
        sender.sendKey(target, vk1)
        val up = api.posted.single { it.message == wmKeyUp }.lParam
        assertEquals(0xC002_0001L, up)
    }

    @Test
    fun `AC-2 matching deactivation messages are posted after key-up`() {
        sender.sendKey(target, vk1)
        assertEquals(8, api.posted.size, "${api.posted}")
        assertEquals(setOf(wmKillFocus, wmActivate, wmActivateApp), messages().drop(5).toSet())
        val deactivation = messageAndWParam().drop(5)
        assertTrue((wmActivate to waInactive) in deactivation, "WM_ACTIVATE(WA_INACTIVE) missing: $deactivation")
        assertTrue((wmActivateApp to 0L) in deactivation, "WM_ACTIVATEAPP(FALSE) missing: $deactivation")
        assertTrue(deactivation.any { it.first == wmKillFocus }, "WM_KILLFOCUS missing: $deactivation")
    }

    @Test
    fun `AC-2 every message goes to the target HWND`() {
        sender.sendKey(target, vk1)
        assertTrue(api.posted.isNotEmpty())
        assertTrue(api.posted.all { it.windowHandle == hwnd }, "${api.posted}")
    }

    @Test
    fun `AC-2 exactly one key-down and one key-up are posted per send`() {
        sender.sendKey(target, vk1)
        assertEquals(1, messages().count { it == wmKeyDown })
        assertEquals(1, messages().count { it == wmKeyUp })
    }

    @Test
    fun `AC-2 uses the scan code MapVirtualKey reports for the layout`() {
        api.scanCodes[0x31] = 0x29
        sender.sendKey(target, vk1)
        assertEquals(
            listOf(0x0029_0001L, 0xC029_0001L),
            api.posted.filter { it.message == wmKeyDown || it.message == wmKeyUp }.map { it.lParam },
        )
    }

    @Test
    fun `AC-8 all posts accepted is reported as API_CALL_SUCCEEDED`() {
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, sender.sendKey(target, vk1))
    }

    @Test
    fun `AC-2 sending twice repeats the full activate-key-deactivate sequence`() {
        sender.sendKey(target, vk1)
        val first = messages()
        api.posted.clear()
        sender.sendKey(target, vk1)
        assertEquals(first, messages())
    }

    // --- Invalid input ------------------------------------------------------

    @Test
    fun `AC-2 scan code 0 posts nothing and is UNSUPPORTED_INPUT_METHOD`() {
        api.scanCodes.remove(0x31)
        assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, sender.sendKey(target, vk1))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-2 scan code wider than 8 bits posts nothing and is UNSUPPORTED_INPUT_METHOD`() {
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
    fun `AC-2 window handle 0 posts nothing and is TARGET_NOT_FOUND`() {
        assertEquals(DeliveryResult.TARGET_NOT_FOUND, sender.sendKey(target.copy(windowHandle = 0L), vk1))
        assertEquals(emptyList(), api.posted)
    }

    @Test
    fun `AC-2 HWND_BROADCAST posts nothing and is TARGET_NOT_FOUND`() {
        // Broadcasting fake activation would reach every top-level window, including the real foreground one.
        assertEquals(DeliveryResult.TARGET_NOT_FOUND, sender.sendKey(target.copy(windowHandle = 0xFFFFL), vk1))
        assertEquals(emptyList(), api.posted)
    }

    // --- Post failures: AC-8 ----------------------------------------------

    @Test
    fun `AC-8 rejected WM_ACTIVATEAPP is ERROR and no key is posted`() {
        api.postResults[wmActivateApp] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertTrue(wmKeyDown !in messages() && wmKeyUp !in messages(), "${messages()}")
    }

    @Test
    fun `AC-8 rejected WM_SETFOCUS is ERROR and no key is posted`() {
        api.postResults[wmSetFocus] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertTrue(wmKeyDown !in messages() && wmKeyUp !in messages(), "${messages()}")
    }

    @Test
    fun `AC-8 rejected key-down is ERROR, key-up is not posted, deactivation is still posted`() {
        api.postResults[wmKeyDown] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertTrue(wmKeyUp !in messages(), "${messages()}")
        assertTrue(wmKillFocus in messages(), "Client left in faked focus state: ${messages()}")
        assertTrue((wmActivateApp to 0L) in messageAndWParam(), "Client left in faked active state: ${messages()}")
    }

    @Test
    fun `AC-8 rejected key-up is ERROR and deactivation is still posted`() {
        api.postResults[wmKeyUp] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertTrue((wmActivate to waInactive) in messageAndWParam(), "${messageAndWParam()}")
    }

    @Test
    fun `AC-8 rejected deactivation message is reported as ERROR`() {
        api.postResults[wmKillFocus] = false
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
    }

    @Test
    fun `AC-8 exception while posting is ERROR and not thrown`() {
        api.throwOn += wmActivate
        assertEquals(DeliveryResult.ERROR, sender.sendKey(target, vk1))
        assertTrue(wmKeyDown !in messages(), "${messages()}")
    }

    @Test
    fun `AC-8 a failure never redirects to another window`() {
        api.postResults[wmKeyDown] = false
        sender.sendKey(target, vk1)
        assertTrue(api.posted.all { it.windowHandle == hwnd }, "${api.posted}")
    }
}
