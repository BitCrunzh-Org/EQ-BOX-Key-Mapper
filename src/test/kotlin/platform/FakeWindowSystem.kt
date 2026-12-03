package platform

/**
 * Hand-written fake of [WindowSystem] for T-4 tests (AC-4).
 *
 * Models a tiny Windows world: which HWNDs exist and which PID owns each, and
 * which processes are running with which start time. Tests mutate it to
 * simulate a window closing, a process restarting, or an HWND being reused.
 */
class FakeWindowSystem : WindowSystem {
    /** HWND -> owning PID. An HWND absent from the map does not exist. */
    val windowOwners = mutableMapOf<Long, Int>()

    /** PID -> process start time. A PID absent from the map is not running. */
    val processStartTimes = mutableMapOf<Int, Long>()

    fun addWindow(windowHandle: Long, processId: Int, processStartTime: Long) {
        windowOwners[windowHandle] = processId
        processStartTimes[processId] = processStartTime
    }

    override fun isWindow(windowHandle: Long): Boolean = windowHandle in windowOwners

    override fun windowProcessId(windowHandle: Long): Int? = windowOwners[windowHandle]

    override fun processStartTime(processId: Int): Long? = processStartTimes[processId]
}
