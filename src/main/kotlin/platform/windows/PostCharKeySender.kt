package platform.windows

import core.DeliveryResult
import core.EqInstance
import core.KeyMessageParams
import core.VirtualKey
import org.slf4j.LoggerFactory
import platform.BackgroundKeySender

/**
 * `post-char` (spec 002 AC-4): posts `WM_KEYDOWN`, `WM_CHAR` and `WM_KEYUP` to
 * the target window with `PostMessage` only. `WM_CHAR` carries the digit
 * character and the key-down `lParam`, as `TranslateMessage` would produce.
 *
 * Only digit keys (VK 0x30..0x39) have a defined character in this spike;
 * any other key posts nothing and is [DeliveryResult.UNSUPPORTED_INPUT_METHOD].
 * [DeliveryResult.API_CALL_SUCCEEDED] does not prove the game acted (AC-8).
 */
class PostCharKeySender(private val api: KeyMessageApi = JnaKeyMessageApi()) : BackgroundKeySender {

    override fun sendKey(instance: EqInstance, key: VirtualKey): DeliveryResult {
        val hwnd = instance.windowHandle
        if (!KeyMessagePosting.isPostableWindow(hwnd)) return DeliveryResult.TARGET_NOT_FOUND
        if (key.code !in DIGIT_KEYS) return DeliveryResult.UNSUPPORTED_INPUT_METHOD

        val scanCode = when (val lookup = KeyMessagePosting.scanCode(api, instance, key, log)) {
            is ScanCodeLookup.Failed -> return lookup.result
            is ScanCodeLookup.Found -> lookup.scanCode
        }

        fun post(message: Int, wParam: Long, lParam: Long) =
            KeyMessagePosting.post(api, instance, hwnd, message, wParam, lParam, log)

        val vk = key.code.toLong()
        // VK_0..VK_9 equal the ASCII codes of '0'..'9'.
        val character = key.code.toLong()
        val down = KeyMessageParams.keyDownLParam(scanCode)
        val ok = post(KeyMessagePosting.WM_KEYDOWN, vk, down) &&
            post(KeyMessagePosting.WM_CHAR, character, down) &&
            post(KeyMessagePosting.WM_KEYUP, vk, KeyMessageParams.keyUpLParam(scanCode))
        return if (ok) DeliveryResult.API_CALL_SUCCEEDED else DeliveryResult.ERROR
    }

    private companion object {
        val DIGIT_KEYS = 0x30..0x39
        val log = LoggerFactory.getLogger(PostCharKeySender::class.java)
    }
}
