package platform.windows

import core.DeliveryResult
import core.EqInstance
import core.KeyMessageParams
import core.VirtualKey
import org.slf4j.LoggerFactory
import platform.BackgroundKeySender

/**
 * `post-diemwin` (spec 002 AC-3): posts the Phase 0 key-down/key-up pair to
 * the target process's `DIEmWin` window instead of its `EverQuest` window.
 *
 * The `DIEmWin` window is a top-level window of the same PID whose class name
 * or title is exactly `DIEmWin`; it is looked up again on every send. Without
 * one, nothing is sent and the result is [DeliveryResult.TARGET_NOT_FOUND].
 * A failed post is never retried and never redirected to the `EverQuest`
 * window (that would silently become the `post` method, technical design §4.4).
 * [DeliveryResult.API_CALL_SUCCEEDED] does not prove the game acted (AC-8).
 */
class DiEmWinKeySender(
    private val api: KeyMessageApi = JnaKeyMessageApi(),
    private val windows: TopLevelWindowApi = JnaTopLevelWindowApi(),
) : BackgroundKeySender {

    override fun sendKey(instance: EqInstance, key: VirtualKey): DeliveryResult {
        val all = try {
            windows.topLevelWindows()
        } catch (e: Exception) {
            log.warn("Window enumeration failed for PID {}", instance.processId, e)
            return DeliveryResult.ERROR
        } catch (e: LinkageError) { // JNA binding failure
            log.warn("Window enumeration failed for PID {}", instance.processId, e)
            return DeliveryResult.ERROR
        }
        val hwnd = all.firstOrNull { it.processId == instance.processId && it.isDiEmWin() }?.windowHandle
        if (hwnd == null || !KeyMessagePosting.isPostableWindow(hwnd)) {
            log.info("No {} window for PID {}", DIEMWIN, instance.processId)
            return DeliveryResult.TARGET_NOT_FOUND
        }

        val scanCode = when (val lookup = KeyMessagePosting.scanCode(api, instance, key, log)) {
            is ScanCodeLookup.Failed -> return lookup.result
            is ScanCodeLookup.Found -> lookup.scanCode
        }

        val vk = key.code.toLong()
        val ok = KeyMessagePosting.post(api, instance, hwnd, KeyMessagePosting.WM_KEYDOWN, vk, KeyMessageParams.keyDownLParam(scanCode), log) &&
            KeyMessagePosting.post(api, instance, hwnd, KeyMessagePosting.WM_KEYUP, vk, KeyMessageParams.keyUpLParam(scanCode), log)
        return if (ok) DeliveryResult.API_CALL_SUCCEEDED else DeliveryResult.ERROR
    }

    private fun TopLevelWindow.isDiEmWin(): Boolean = className == DIEMWIN || title == DIEMWIN

    private companion object {
        const val DIEMWIN = "DIEmWin"
        val log = LoggerFactory.getLogger(DiEmWinKeySender::class.java)
    }
}
