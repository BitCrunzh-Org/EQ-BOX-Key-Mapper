package app

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * T-6 / AC-7: the tool never changes the foreground window and never calls
 * `SendInput` (spec.md AC-7; technical design §3, §4.4: no silent fallback to
 * `SendInput`, never change the foreground window as a side effect).
 *
 * Static check over all Kotlin/Java sources in `src/main`. Forbidden:
 *  - system-input injection: `SendInput`, `keybd_event`, `mouse_event`,
 *    `java.awt.Robot`, `BlockInput`;
 *  - foreground/activation/focus changes: `SetForegroundWindow`,
 *    `AllowSetForegroundWindow`, `LockSetForegroundWindow`, `SetActiveWindow`,
 *    `SetFocus`, `BringWindowToTop`, `SwitchToThisWindow`, `AttachThreadInput`,
 *    `ShowWindow`/`ShowWindowAsync`, `SetWindowPos`, `SetWindowPlacement`,
 *    `OpenIcon`, `SPI_SETFOREGROUNDLOCKTIMEOUT`;
 *  - faked activation/focus messages: `WM_ACTIVATE`, `WM_ACTIVATEAPP`,
 *    `WM_NCACTIVATE`, `WM_MOUSEACTIVATE`, `WM_SETFOCUS`;
 *  - synchronous/alternative message delivery (plan.md: "PostMessage only"):
 *    `SendMessage`, `SendMessageTimeout`, `SendMessageCallback`,
 *    `SendNotifyMessage`.
 * Win32 `A`/`W` suffixed names (e.g. `SendMessageW`) are matched too.
 *
 * Comments (line, block, nested block, KDoc) are stripped first so
 * documentation that names a forbidden API does not cause a false positive.
 * String literals are still scanned because JNA can bind functions by name.
 * A `//` inside a string literal does not hide the rest of the line.
 */
class ForegroundAndInjectionSafetyTest {

    private val mainSources = File("src/main")

    private val forbidden = listOf(
        // system-wide input injection (goes to the foreground, not the target)
        "SendInput",
        "keybd_event",
        "mouse_event",
        "Robot",
        "BlockInput",
        // foreground / activation / focus changes
        "SetForegroundWindow",
        "AllowSetForegroundWindow",
        "LockSetForegroundWindow",
        "SetActiveWindow",
        "SetFocus",
        "BringWindowToTop",
        "SwitchToThisWindow",
        "AttachThreadInput",
        "ShowWindow",
        "ShowWindowAsync",
        "SetWindowPos",
        "SetWindowPlacement",
        "OpenIcon",
        "SPI_SETFOREGROUNDLOCKTIMEOUT",
        // faked activation / focus messages
        "WM_ACTIVATE",
        "WM_ACTIVATEAPP",
        "WM_NCACTIVATE",
        "WM_MOUSEACTIVATE",
        "WM_SETFOCUS",
        // delivery other than PostMessage
        "SendMessage",
        "SendMessageTimeout",
        "SendMessageCallback",
        "SendNotifyMessage",
    )

    /**
     * Removes comments outside string literals; keeps string contents.
     * Handles `//`, nested block comments, `"..."` with escapes, raw `"""..."""`
     * strings and char literals.
     */
    private fun stripComments(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        val n = source.length
        fun at(s: String) = source.startsWith(s, i)
        while (i < n) {
            when {
                at("//") -> {
                    while (i < n && source[i] != '\n') i++
                }
                at("/*") -> {
                    var depth = 0
                    while (i < n) {
                        if (at("/*")) { depth++; i += 2 }
                        else if (at("*/")) { depth--; i += 2; if (depth == 0) break }
                        else i++
                    }
                    out.append(' ')
                }
                at("\"\"\"") -> {
                    val end = source.indexOf("\"\"\"", i + 3).let { if (it < 0) n else it + 3 }
                    out.append(source, i, end)
                    i = end
                }
                source[i] == '"' || source[i] == '\'' -> {
                    val quote = source[i]
                    out.append(quote)
                    i++
                    while (i < n && source[i] != quote && source[i] != '\n') {
                        if (source[i] == '\\' && i + 1 < n) { out.append(source[i]); i++ }
                        out.append(source[i]); i++
                    }
                    if (i < n) { out.append(source[i]); i++ }
                }
                else -> { out.append(source[i]); i++ }
            }
        }
        return out.toString()
    }

    private fun findViolations(source: String): List<String> {
        val code = stripComments(source)
        return forbidden.filter { Regex("\\b${Regex.escape(it)}[AW]?\\b").containsMatchIn(code) }
    }

    @Test
    fun `AC-7 main sources never call SendInput or change the foreground window`() {
        assertTrue(mainSources.isDirectory, "Missing ${mainSources.absolutePath}")
        val files = mainSources.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .toList()
        assertTrue(files.isNotEmpty(), "No sources found under ${mainSources.absolutePath}")
        val offenders = files
            .mapNotNull { f -> findViolations(f.readText()).takeIf { it.isNotEmpty() }?.let { "${f.path}: $it" } }
        assertTrue(
            offenders.isEmpty(),
            "Forbidden input-injection / focus APIs in main sources (AC-7):\n${offenders.joinToString("\n")}",
        )
    }

    // --- Scanner self-tests, so the check above cannot pass vacuously ---------

    @Test
    fun `AC-7 static check flags SendInput and keybd_event calls`() {
        assertEquals(listOf("SendInput"), findViolations("User32.INSTANCE.SendInput(WinDef.DWORD(1), inputs, size)"))
        assertEquals(listOf("keybd_event"), findViolations("keybd_event(0x31, 0, 0, 0)"))
    }

    @Test
    fun `AC-7 static check flags foreground and focus changes`() {
        assertEquals(listOf("SetForegroundWindow"), findViolations("user32.SetForegroundWindow(hwnd)"))
        assertEquals(listOf("AttachThreadInput"), findViolations("AttachThreadInput(a, b, true)"))
        assertEquals(listOf("ShowWindow"), findViolations("User32.INSTANCE.ShowWindow(hwnd, SW_RESTORE)"))
        assertEquals(listOf("SetFocus"), findViolations("SetFocus(hwnd)"))
        assertEquals(listOf("WM_ACTIVATE"), findViolations("post(hwnd, WM_ACTIVATE, 1, 0)"))
    }

    @Test
    fun `AC-7 static check flags A and W suffixed names and name-based JNA binding`() {
        assertEquals(listOf("SendMessage"), findViolations("lib.SendMessageW(hwnd, msg, w, l)"))
        assertEquals(listOf("SendInput"), findViolations("Function.getFunction(\"user32\", \"SendInput\")"))
    }

    @Test
    fun `AC-7 static check flags java awt Robot`() {
        assertEquals(listOf("Robot"), findViolations("import java.awt.Robot\nval r = Robot()"))
    }

    @Test
    fun `AC-7 static check ignores forbidden names in comments and KDoc`() {
        val source = """
            /** Never calls SendInput or SetForegroundWindow. */
            fun f() = 1 // no ShowWindow, no keybd_event
            /* outer /* nested SetFocus */ still comment AttachThreadInput */
        """.trimIndent()
        assertEquals(emptyList(), findViolations(source))
    }

    @Test
    fun `AC-7 static check is not fooled by a double slash inside a string`() {
        assertEquals(listOf("SendInput"), findViolations("val u = \"http://x\"; SendInput(a, b, c)"))
    }

    @Test
    fun `AC-7 static check allows PostMessage, window queries and similar names`() {
        val source = """
            User32.INSTANCE.PostMessage(hwnd, WM_KEYDOWN, wParam, lParam)
            User32.INSTANCE.IsWindowVisible(hwnd)
            User32.INSTANCE.GetForegroundWindow()
            MapVirtualKey(vk, MAPVK_VK_TO_VSC)
        """.trimIndent()
        assertEquals(emptyList(), findViolations(source))
    }
}
