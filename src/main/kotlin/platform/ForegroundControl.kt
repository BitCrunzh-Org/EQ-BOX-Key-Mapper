package platform

import core.VirtualKey

/**
 * Foreground-window control and system-input key sending for the spec 002
 * focus-hop experiment (AC-5). Implemented with JNA in `platform.windows`
 * (T-4, `FocusHopKeySender`); no JNA here.
 */
interface ForegroundControl {
    /** Current foreground HWND (GetForegroundWindow), or null if none. */
    fun foregroundWindow(): Long?

    /** Asks Windows to make [windowHandle] foreground; false if Windows refused. */
    fun requestForeground(windowHandle: Long): Boolean

    /**
     * Sends key-down + key-up for [key] through the normal system input path;
     * true only if the API accepted both events.
     */
    fun sendKeyViaSystemInput(key: VirtualKey): Boolean
}
