package platform

import core.VirtualKey

/**
 * Hand-written fake of [ForegroundControl] for spec 002 T-3 (AC-5, AC-6).
 *
 * Models which window is foreground, which windows Windows refuses to make
 * foreground, and a fake monotonic clock ([now], in ms) that advances by a
 * fixed cost on each foreground request and each key send. Every key send is
 * recorded together with the window that was foreground at that moment, so
 * tests can prove a key is never sent while a non-target window is foreground.
 */
class FakeForegroundControl(initialForeground: Long?) : ForegroundControl {

    /** The window Windows currently treats as foreground (null = none). */
    var foreground: Long? = initialForeground

    /** Windows for which a foreground request is refused (returns false, nothing changes). */
    val refusedHandles = mutableSetOf<Long>()

    /**
     * Windows for which a foreground request reports success but the
     * foreground actually becomes [stealer] (another window grabbed focus,
     * or Windows only flashed the taskbar button).
     */
    val requestsLieFor = mutableSetOf<Long>()
    var stealer: Long = 0x5EE1L

    /** Result returned by [sendKeyViaSystemInput]. */
    var sendKeySucceeds: Boolean = true

    /** If set, [sendKeyViaSystemInput] throws it (after recording nothing). */
    var sendKeyThrows: RuntimeException? = null

    /** Fake monotonic clock in milliseconds. */
    var now: Long = 1_000L
    var requestCostMillis: Long = 10L
    var sendCostMillis: Long = 5L

    /** Every HWND passed to [requestForeground], in order. */
    val requestedHandles = mutableListOf<Long>()

    /** A key the plan sent, and the foreground window at the moment it was sent. */
    data class SentKey(val key: VirtualKey, val foregroundAtSend: Long?)

    val sentKeys = mutableListOf<SentKey>()

    override fun foregroundWindow(): Long? = foreground

    override fun requestForeground(windowHandle: Long): Boolean {
        now += requestCostMillis
        requestedHandles += windowHandle
        return when (windowHandle) {
            in refusedHandles -> false
            in requestsLieFor -> { foreground = stealer; true }
            else -> { foreground = windowHandle; true }
        }
    }

    override fun sendKeyViaSystemInput(key: VirtualKey): Boolean {
        now += sendCostMillis
        sendKeyThrows?.let { throw it }
        sentKeys += SentKey(key, foreground)
        return sendKeySucceeds
    }
}
