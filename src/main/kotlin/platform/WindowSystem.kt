package platform

/**
 * Minimal window/process queries used to revalidate a target before sending
 * (AC-4). Implemented with JNA in `platform.windows`; no JNA here.
 */
interface WindowSystem {
    /** Whether [windowHandle] still identifies an existing window (`IsWindow`). */
    fun isWindow(windowHandle: Long): Boolean

    /** PID owning [windowHandle] (`GetWindowThreadProcessId`), or null if unknown. */
    fun windowProcessId(windowHandle: Long): Int?

    /** Start time of [processId], or null if the process is not running or unreadable. */
    fun processStartTime(processId: Int): Long?
}
