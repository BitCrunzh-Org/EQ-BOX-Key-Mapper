package platform.windows

import core.DeliveryResult
import core.EqInstance
import core.KeyMessageParams
import core.VirtualKey
import org.slf4j.LoggerFactory
import platform.BackgroundKeySender

/**
 * Sends a key to a background EQ window with `PostMessage(WM_KEYDOWN)` followed
 * by `PostMessage(WM_KEYUP)` to the instance's HWND (AC-5). This is the only
 * method attempted: no retry, no other window, no fallback to any other input
 * mechanism (technical design §4.4, AC-7). The foreground window is never touched.
 *
 * [DeliveryResult.API_CALL_SUCCEEDED] means both `PostMessage` calls returned
 * non-zero; it does not prove that the game processed the key (AC-6).
 */
class PostMessageKeySender(private val api: KeyMessageApi = JnaKeyMessageApi()) : BackgroundKeySender {

    override fun sendKey(instance: EqInstance, key: VirtualKey): DeliveryResult {
        val hwnd = instance.windowHandle
        // NULL posts to this thread's queue; HWND_BROADCAST reaches every top-level window.
        if (hwnd == 0L || hwnd == HWND_BROADCAST) return DeliveryResult.TARGET_NOT_FOUND

        val scanCode = try {
            api.mapVirtualKeyToScanCode(key.code)
        } catch (e: Exception) {
            log.warn("Scan-code lookup failed for PID {}", instance.processId, e)
            return DeliveryResult.ERROR
        } catch (e: LinkageError) { // JNA binding failure
            log.warn("Scan-code lookup failed for PID {}", instance.processId, e)
            return DeliveryResult.ERROR
        }
        if (scanCode !in 0x01..0xFF) return DeliveryResult.UNSUPPORTED_INPUT_METHOD

        val wParam = key.code.toLong()
        if (!post(instance, WM_KEYDOWN, wParam, KeyMessageParams.keyDownLParam(scanCode))) return DeliveryResult.ERROR
        if (!post(instance, WM_KEYUP, wParam, KeyMessageParams.keyUpLParam(scanCode))) return DeliveryResult.ERROR
        return DeliveryResult.API_CALL_SUCCEEDED
    }

    private fun post(instance: EqInstance, message: Int, wParam: Long, lParam: Long): Boolean {
        val accepted = try {
            api.postMessage(instance.windowHandle, message, wParam, lParam)
        } catch (e: Exception) {
            log.warn("PostMessage 0x{} to PID {} threw", Integer.toHexString(message), instance.processId, e)
            return false
        } catch (e: LinkageError) { // JNA binding failure
            log.warn("PostMessage 0x{} to PID {} threw", Integer.toHexString(message), instance.processId, e)
            return false
        }
        if (!accepted) log.warn("PostMessage 0x{} to PID {} was rejected", Integer.toHexString(message), instance.processId)
        return accepted
    }

    private companion object {
        const val WM_KEYDOWN = 0x0100
        const val WM_KEYUP = 0x0101
        const val HWND_BROADCAST = 0xFFFFL
        val log = LoggerFactory.getLogger(PostMessageKeySender::class.java)
    }
}
