package platform.windows

/**
 * Hand-written fake of [TopLevelWindowApi] for 002 T-2 tests (AC-3).
 *
 * [windows] is the list `topLevelWindows()` returns, as if from
 * `EnumWindows` + `GetWindowThreadProcessId` + `GetClassNameW` +
 * `GetWindowTextW`. When [throws] is set, the enumeration throws instead.
 */
class FakeTopLevelWindowApi(
    val windows: MutableList<TopLevelWindow> = mutableListOf(),
) : TopLevelWindowApi {

    /** When set, `topLevelWindows` throws this. */
    var throws: RuntimeException? = null

    override fun topLevelWindows(): List<TopLevelWindow> {
        throws?.let { throw it }
        return windows.toList()
    }
}
