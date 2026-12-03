package core

/**
 * A running EverQuest client window (technical design §6).
 *
 * Identity is [processId] + [processStartTime]; [windowHandle] alone is never
 * used as identity because HWND and PID values can be reused (§4.1).
 * [executablePath] is null when the path cannot be read without elevation.
 */
data class EqInstance(
    val processId: Int,
    val processStartTime: Long,
    val windowHandle: Long,
    val windowTitle: String,
    val executablePath: String?,
)
