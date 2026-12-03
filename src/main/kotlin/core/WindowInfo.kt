package core

/**
 * One top-level window of a process, as listed by discovery (AC-2).
 *
 * Every window of a process is reported; the first HWND is not assumed to be
 * the game window.
 */
data class WindowInfo(
    val processId: Int,
    val processStartTime: Long,
    val windowHandle: Long,
    val windowTitle: String,
    val visible: Boolean,
    val foreground: Boolean,
)
