package platform.windows

/**
 * Hand-written fake of [KeyMessageApi] for T-6 tests (AC-5, AC-7).
 *
 * Records every posted message in order and lets a test decide, per message,
 * whether `PostMessage` succeeds, fails, or throws. [scanCodes] maps a
 * virtual-key code to the value `MapVirtualKey(vk, MAPVK_VK_TO_VSC)` would
 * return; a code absent from the map yields 0 ("no translation"), as Windows
 * does.
 */
class RecordingKeyMessageApi(
    val scanCodes: MutableMap<Int, Int> = mutableMapOf(0x31 to 0x02),
) : KeyMessageApi {

    data class Posted(val windowHandle: Long, val message: Int, val wParam: Long, val lParam: Long)

    /** Messages handed to `postMessage`, in call order (including ones that "failed"). */
    val posted = mutableListOf<Posted>()

    /** Result returned for a given message id; default is success. */
    val postResults = mutableMapOf<Int, Boolean>()

    /** Message ids for which `postMessage` throws instead of returning. */
    val throwOn = mutableSetOf<Int>()

    /** When set, `mapVirtualKeyToScanCode` throws this. */
    var mapThrows: RuntimeException? = null

    override fun mapVirtualKeyToScanCode(virtualKeyCode: Int): Int {
        mapThrows?.let { throw it }
        return scanCodes[virtualKeyCode] ?: 0
    }

    override fun postMessage(windowHandle: Long, message: Int, wParam: Long, lParam: Long): Boolean {
        posted += Posted(windowHandle, message, wParam, lParam)
        if (message in throwOn) throw IllegalStateException("simulated native failure for message 0x%04X".format(message))
        return postResults[message] ?: true
    }
}
