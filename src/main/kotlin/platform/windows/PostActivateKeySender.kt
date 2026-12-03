package platform.windows

import core.DeliveryResult
import core.EqInstance
import core.KeyMessageParams
import core.VirtualKey
import org.slf4j.LoggerFactory
import platform.BackgroundKeySender

/**
 * `post-activate` (spec 002 AC-2): posts faked activation messages to the
 * target window, then the Phase 0 key-down/key-up pair, then the matching
 * deactivation messages, all with `PostMessage` to the instance's HWND.
 *
 * Sequence: activate-app(TRUE), activate(WA_ACTIVE), set-focus, key-down,
 * key-up, then in mirror order kill-focus, activate(WA_INACTIVE),
 * activate-app(FALSE). The messages only tell the window it is active; no
 * focus-changing API is called, so the real foreground window never changes
 * (AC-7 exemption covers only the message names).
 *
 * If an activation message is rejected, the key is not posted. Once any
 * activation message was accepted, the deactivation messages are always
 * posted so the client is not left in a faked active state.
 *
 * [DeliveryResult.API_CALL_SUCCEEDED] means every `PostMessage` returned
 * non-zero; it does not prove the game processed the key (AC-8).
 */
class PostActivateKeySender(private val api: KeyMessageApi = JnaKeyMessageApi()) : BackgroundKeySender {

    override fun sendKey(instance: EqInstance, key: VirtualKey): DeliveryResult {
        val hwnd = instance.windowHandle
        if (!KeyMessagePosting.isPostableWindow(hwnd)) return DeliveryResult.TARGET_NOT_FOUND

        val scanCode = when (val lookup = KeyMessagePosting.scanCode(api, instance, key, log)) {
            is ScanCodeLookup.Failed -> return lookup.result
            is ScanCodeLookup.Found -> lookup.scanCode
        }

        fun post(message: Int, wParam: Long, lParam: Long = 0L) =
            KeyMessagePosting.post(api, instance, hwnd, message, wParam, lParam, log)

        var anyActivationAccepted = false
        var ok = true
        for ((message, wParam) in ACTIVATION) {
            if (!post(message, wParam)) {
                ok = false
                break
            }
            anyActivationAccepted = true
        }

        if (ok) {
            val vk = key.code.toLong()
            ok = post(KeyMessagePosting.WM_KEYDOWN, vk, KeyMessageParams.keyDownLParam(scanCode)) &&
                post(KeyMessagePosting.WM_KEYUP, vk, KeyMessageParams.keyUpLParam(scanCode))
        }

        if (anyActivationAccepted) {
            // Best effort: post every deactivation message even if one is rejected.
            for ((message, wParam) in DEACTIVATION) {
                if (!post(message, wParam)) ok = false
            }
        }

        return if (ok) DeliveryResult.API_CALL_SUCCEEDED else DeliveryResult.ERROR
    }

    private companion object {
        const val WM_ACTIVATE = 0x0006
        const val WM_SETFOCUS = 0x0007
        const val WM_KILLFOCUS = 0x0008
        const val WM_ACTIVATEAPP = 0x001C
        const val WA_INACTIVE = 0L
        const val WA_ACTIVE = 1L
        const val TRUE = 1L
        const val FALSE = 0L

        /** Message and wParam, in posting order. */
        val ACTIVATION = listOf(
            WM_ACTIVATEAPP to TRUE,
            WM_ACTIVATE to WA_ACTIVE,
            WM_SETFOCUS to 0L,
        )

        /** Mirror of [ACTIVATION]. */
        val DEACTIVATION = listOf(
            WM_KILLFOCUS to 0L,
            WM_ACTIVATE to WA_INACTIVE,
            WM_ACTIVATEAPP to FALSE,
        )

        val log = LoggerFactory.getLogger(PostActivateKeySender::class.java)
    }
}
