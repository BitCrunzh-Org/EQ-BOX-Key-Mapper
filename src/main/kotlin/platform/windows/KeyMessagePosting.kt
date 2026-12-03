package platform.windows

import core.DeliveryResult
import core.EqInstance
import core.VirtualKey
import org.slf4j.Logger

/** Outcome of the scan-code lookup shared by the message-variant senders. */
internal sealed interface ScanCodeLookup {
    /** A usable single-byte scan code. */
    data class Found(val scanCode: Int) : ScanCodeLookup

    /** No usable scan code; nothing may be posted and [result] is reported. */
    data class Failed(val result: DeliveryResult) : ScanCodeLookup
}

/**
 * Shared `PostMessage` helpers for the 002 message-variant senders
 * (`post-activate`, `post-diemwin`, `post-char`). Same rules as the Phase 0
 * [PostMessageKeySender]: one attempt per message, never throws, no other
 * delivery mechanism.
 */
internal object KeyMessagePosting {
    const val WM_KEYDOWN = 0x0100
    const val WM_KEYUP = 0x0101
    const val WM_CHAR = 0x0102
    private const val HWND_BROADCAST = 0xFFFFL

    /** NULL posts to this thread's queue; HWND_BROADCAST reaches every top-level window. */
    fun isPostableWindow(windowHandle: Long): Boolean = windowHandle != 0L && windowHandle != HWND_BROADCAST

    /** `MapVirtualKey` for [key]; 0 or a multi-byte code is [DeliveryResult.UNSUPPORTED_INPUT_METHOD]. */
    fun scanCode(api: KeyMessageApi, instance: EqInstance, key: VirtualKey, log: Logger): ScanCodeLookup {
        val scanCode = try {
            api.mapVirtualKeyToScanCode(key.code)
        } catch (e: Exception) {
            log.warn("Scan-code lookup failed for PID {}", instance.processId, e)
            return ScanCodeLookup.Failed(DeliveryResult.ERROR)
        } catch (e: LinkageError) { // JNA binding failure
            log.warn("Scan-code lookup failed for PID {}", instance.processId, e)
            return ScanCodeLookup.Failed(DeliveryResult.ERROR)
        }
        if (scanCode !in 0x01..0xFF) return ScanCodeLookup.Failed(DeliveryResult.UNSUPPORTED_INPUT_METHOD)
        return ScanCodeLookup.Found(scanCode)
    }

    /** One `PostMessage` to [windowHandle]; true only if the API accepted it. Never throws. */
    fun post(
        api: KeyMessageApi,
        instance: EqInstance,
        windowHandle: Long,
        message: Int,
        wParam: Long,
        lParam: Long,
        log: Logger,
    ): Boolean {
        val accepted = try {
            api.postMessage(windowHandle, message, wParam, lParam)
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
}
