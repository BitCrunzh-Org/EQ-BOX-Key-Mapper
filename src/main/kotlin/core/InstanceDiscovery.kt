package core

/**
 * A running process as read from the OS process list (Toolhelp snapshot).
 *
 * [executableName] is the file name only (e.g. `eqgame.exe`).
 * [processStartTime] is null when it could not be read (process exited or not
 * queryable without elevation); [executablePath] is null when unreadable.
 */
data class ProcessSnapshot(
    val processId: Int,
    val executableName: String,
    val processStartTime: Long?,
    val executablePath: String?,
)

/** One top-level window as read from `EnumWindows` and related calls. */
data class WindowSnapshot(
    val windowHandle: Long,
    val processId: Int,
    val windowTitle: String,
    val visible: Boolean,
)

/**
 * A running EQ process and all its top-level windows in enumeration order
 * (AC-1, AC-2). Identity is [processId] + [processStartTime] (§4.1).
 */
data class EqProcess(
    val processId: Int,
    val processStartTime: Long,
    val executableName: String,
    val executablePath: String?,
    val windows: List<WindowInfo>,
)

/** Pure discovery rules applied to OS snapshots (AC-1, AC-2). No OS access. */
object InstanceDiscovery {

    const val DEFAULT_EXECUTABLE_NAME = "eqgame.exe"

    /**
     * Returns every process whose executable name equals [executableName]
     * (exact, case-insensitive) and whose start time is known, each with all
     * of its windows from [windows] in their original order. Only the window
     * equal to [foregroundWindow] is flagged as foreground.
     */
    fun discover(
        executableName: String,
        processes: List<ProcessSnapshot>,
        windows: List<WindowSnapshot>,
        foregroundWindow: Long?,
    ): List<EqProcess> {
        val windowsByPid = windows.groupBy { it.processId }
        return processes
            .filter { it.executableName.equals(executableName, ignoreCase = true) }
            .mapNotNull { p ->
                val startTime = p.processStartTime ?: return@mapNotNull null
                EqProcess(
                    processId = p.processId,
                    processStartTime = startTime,
                    executableName = p.executableName,
                    executablePath = p.executablePath,
                    windows = windowsByPid[p.processId].orEmpty().map { w ->
                        WindowInfo(
                            processId = p.processId,
                            processStartTime = startTime,
                            windowHandle = w.windowHandle,
                            windowTitle = w.windowTitle,
                            visible = w.visible,
                            foreground = foregroundWindow != null && w.windowHandle == foregroundWindow,
                        )
                    },
                )
            }
    }

    /** One [EqInstance] per top-level window of every process (technical design §6). */
    fun instances(processes: List<EqProcess>): List<EqInstance> =
        processes.flatMap { p ->
            p.windows.map { w ->
                EqInstance(
                    processId = p.processId,
                    processStartTime = p.processStartTime,
                    windowHandle = w.windowHandle,
                    windowTitle = w.windowTitle,
                    executablePath = p.executablePath,
                )
            }
        }
}
