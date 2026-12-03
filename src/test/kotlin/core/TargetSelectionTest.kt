package core

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * T-4 / AC-3: the user selects a target by list index; invalid input is
 * rejected without sending anything.
 *
 * Assumed API (package `core`, pure Kotlin):
 * ```
 * sealed interface SelectionResult<out T> {
 *     data class Selected<out T>(val target: T) : SelectionResult<T>
 *     data class Rejected(val reason: String) : SelectionResult<Nothing>
 * }
 * object TargetSelection {
 *     fun <T> select(input: String?, candidates: List<T>): SelectionResult<T>
 * }
 * ```
 * `input` is the raw line typed by the user (null at end of input).
 *
 * The spec does not say whether the list index is 0- or 1-based. These tests
 * assume 0-based ([FIRST_INDEX]); changing that constant is the only edit
 * needed if the spec settles on 1-based.
 *
 * "Without sending anything" is covered here by selection being a pure
 * function whose rejection carries no target; the end-to-end "nothing is
 * sent" check belongs to the CLI flow (T-7).
 */
class TargetSelectionTest {

    private companion object {
        const val FIRST_INDEX = 0
    }

    private fun instance(pid: Int, hwnd: Long, title: String = "EverQuest") = EqInstance(
        processId = pid,
        processStartTime = 1_000L + pid,
        windowHandle = hwnd,
        windowTitle = title,
        executablePath = null,
    )

    private val a = instance(pid = 100, hwnd = 0x10L)
    private val b = instance(pid = 100, hwnd = 0x11L, title = "")
    private val c = instance(pid = 200, hwnd = 0x20L)
    private val candidates = listOf(a, b, c)

    private fun <T> selected(r: SelectionResult<T>): T = when (r) {
        is SelectionResult.Selected -> r.target
        is SelectionResult.Rejected -> fail("Expected a selection, got rejection: ${r.reason}")
    }

    private fun assertRejected(input: String?, list: List<EqInstance> = candidates) {
        when (val r = TargetSelection.select(input, list)) {
            is SelectionResult.Selected -> fail("Input '$input' should be rejected but selected ${r.target}")
            is SelectionResult.Rejected -> assertTrue(r.reason.isNotBlank(), "Rejection must explain why")
        }
    }

    @Test
    fun `AC-3 selects the first entry by its list index`() {
        assertEquals(a, selected(TargetSelection.select("$FIRST_INDEX", candidates)))
    }

    @Test
    fun `AC-3 selects a middle entry by its list index`() {
        assertEquals(b, selected(TargetSelection.select("${FIRST_INDEX + 1}", candidates)))
    }

    @Test
    fun `AC-3 selects the last entry by its list index`() {
        assertEquals(c, selected(TargetSelection.select("${FIRST_INDEX + 2}", candidates)))
    }

    @Test
    fun `AC-3 distinguishes two windows of the same process by index`() {
        // a and b share a PID; the index picks the window, not the process.
        assertEquals(0x11L, selected(TargetSelection.select("${FIRST_INDEX + 1}", candidates)).windowHandle)
    }

    @Test
    fun `AC-3 accepts surrounding whitespace and a trailing newline`() {
        assertEquals(b, selected(TargetSelection.select("  ${FIRST_INDEX + 1}\r\n", candidates)))
    }

    @Test
    fun `AC-3 works for any candidate type such as WindowInfo`() {
        val w = WindowInfo(
            processId = 7, processStartTime = 9L, windowHandle = 0x70L,
            windowTitle = "EverQuest", visible = true, foreground = false,
        )
        assertEquals(w, selected(TargetSelection.select("$FIRST_INDEX", listOf(w))))
    }

    @Test
    fun `AC-3 rejects an index one past the end`() {
        assertRejected("${FIRST_INDEX + candidates.size}")
    }

    @Test
    fun `AC-3 rejects an index far out of range`() {
        assertRejected("1000")
    }

    @Test
    fun `AC-3 rejects an index below the first index`() {
        assertRejected("${FIRST_INDEX - 1}")
    }

    @Test
    fun `AC-3 rejects a negative index`() {
        assertRejected("-5")
    }

    @Test
    fun `AC-3 rejects non-numeric selection`() {
        assertRejected("abc")
    }

    @Test
    fun `AC-3 rejects a window title instead of an index`() {
        assertRejected("EverQuest")
    }

    @Test
    fun `AC-3 rejects empty input`() {
        assertRejected("")
    }

    @Test
    fun `AC-3 rejects whitespace-only input`() {
        assertRejected("   \t ")
    }

    @Test
    fun `AC-3 rejects end of input`() {
        assertRejected(null)
    }

    @Test
    fun `AC-3 rejects a decimal number`() {
        assertRejected("${FIRST_INDEX}.0")
    }

    @Test
    fun `AC-3 rejects a hexadecimal number`() {
        assertRejected("0x1")
    }

    @Test
    fun `AC-3 rejects more than one index`() {
        assertRejected("$FIRST_INDEX ${FIRST_INDEX + 1}")
    }

    @Test
    fun `AC-3 rejects a number that overflows Int`() {
        assertRejected("99999999999999999999")
    }

    @Test
    fun `AC-3 rejects any index when the candidate list is empty`() {
        assertRejected("$FIRST_INDEX", emptyList())
    }
}
