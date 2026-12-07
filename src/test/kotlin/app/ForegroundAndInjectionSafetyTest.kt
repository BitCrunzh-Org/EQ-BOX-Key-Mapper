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
 *
 * 002 AC-7 narrows this with named exemptions ([exemptions]): exactly the
 * file `platform/windows/PostActivateKeySender.kt` may name exactly the faked
 * activation messages it posts for 002 AC-2 (`WM_ACTIVATEAPP`, `WM_ACTIVATE`,
 * `WM_SETFOCUS`, `WM_KILLFOCUS`). Every other forbidden name still applies to
 * that file, and every other file keeps the full list. `WM_KILLFOCUS` is
 * forbidden for everyone else.
 *
 * 002 T-4 adds the second named exemption: exactly the file
 * `platform/windows/FocusHopKeySender.kt` may use exactly `SendInput` and
 * `SetForegroundWindow` (002 AC-5 (c), (d), (e)). The JNA implementation of
 * `platform.ForegroundControl` lives in that same file. No other
 * focus-changing call is exempted: `GetForegroundWindow` is not forbidden,
 * and `AllowSetForegroundWindow` (lets *another* process take the
 * foreground), `AttachThreadInput` (joins another process's input queue),
 * `LockSetForegroundWindow`, `SPI_SETFOREGROUNDLOCKTIMEOUT`, `SetFocus`,
 * `BringWindowToTop`, `SwitchToThisWindow`, `ShowWindow` etc. are workarounds
 * plan.md rules out ("no workaround that needs elevation or hooks into other
 * processes"). If Windows refuses, AC-5 (f) applies instead.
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
        "WM_KILLFOCUS",
        // delivery other than PostMessage
        "SendMessage",
        "SendMessageTimeout",
        "SendMessageCallback",
        "SendNotifyMessage",
    )

    /**
     * 002 AC-7 named exemptions: path relative to `src/main` (with `/`
     * separators) -> forbidden names that file may use. Keep this narrow;
     * a self-test below pins its exact contents.
     */
    private val exemptions: Map<String, Set<String>> = mapOf(
        "kotlin/platform/windows/PostActivateKeySender.kt" to
            setOf("WM_ACTIVATEAPP", "WM_ACTIVATE", "WM_SETFOCUS", "WM_KILLFOCUS"),
        "kotlin/platform/windows/FocusHopKeySender.kt" to
            setOf("SendInput", "SetForegroundWindow"),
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

    /** Forbidden names used in [source]; [relativePath] (under `src/main`) selects any exemption. */
    private fun findViolations(source: String, relativePath: String? = null): List<String> {
        val code = stripComments(source)
        val allowed = relativePath?.let { exemptions[it] }.orEmpty()
        return forbidden
            .filter { it !in allowed }
            .filter { Regex("\\b${Regex.escape(it)}[AW]?\\b").containsMatchIn(code) }
    }

    @Test
    fun `AC-7 main sources never call SendInput or change the foreground window`() {
        assertTrue(mainSources.isDirectory, "Missing ${mainSources.absolutePath}")
        val files = mainSources.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .toList()
        assertTrue(files.isNotEmpty(), "No sources found under ${mainSources.absolutePath}")
        val offenders = files
            .mapNotNull { f -> findViolations(f.readText(), f.relativeTo(mainSources).invariantSeparatorsPath).takeIf { it.isNotEmpty() }?.let { "${f.path}: $it" } }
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

    // --- 002 AC-7: the PostActivateKeySender exemption is exactly this narrow ---

    private val postActivatePath = "kotlin/platform/windows/PostActivateKeySender.kt"
    private val activationNames = setOf("WM_ACTIVATEAPP", "WM_ACTIVATE", "WM_SETFOCUS", "WM_KILLFOCUS")

    private val focusHopPath = "kotlin/platform/windows/FocusHopKeySender.kt"
    private val focusHopNames = setOf("SendInput", "SetForegroundWindow")

    @Test
    fun `AC-7 exemptions are exactly PostActivateKeySender activation messages and FocusHopKeySender SendInput and SetForegroundWindow`() {
        assertEquals(
            mapOf(
                postActivatePath to activationNames,
                focusHopPath to focusHopNames,
            ),
            exemptions,
        )
    }

    @Test
    fun `AC-7 every exempted name is on the forbidden list, so the exemption is not vacuous`() {
        val all = exemptions.values.flatten().toSet()
        assertTrue(forbidden.containsAll(all), "Not forbidden: ${all - forbidden.toSet()}")
    }

    @Test
    fun `AC-7 every exempted file exists in main sources, so no exemption is stale`() {
        val missing = exemptions.keys.filterNot { File(mainSources, it).isFile }
        assertTrue(missing.isEmpty(), "Exempted files not found under ${mainSources.absolutePath}: $missing")
    }

    @Test
    fun `AC-7 PostActivateKeySender may name the activation messages it posts`() {
        val source = """
            const val WM_ACTIVATEAPP = 0x001C
            const val WM_ACTIVATE = 0x0006
            const val WM_SETFOCUS = 0x0007
            const val WM_KILLFOCUS = 0x0008
            api.postMessage(hwnd, WM_ACTIVATE, WA_ACTIVE, 0L)
        """.trimIndent()
        assertEquals(emptyList(), findViolations(source, postActivatePath))
    }

    @Test
    fun `AC-7 PostActivateKeySender is still forbidden every focus-changing and injection API`() {
        val source = """
            user32.SetForegroundWindow(hwnd)
            SendInput(1, inputs, size)
            SetFocus(hwnd)
            SendMessageW(hwnd, WM_ACTIVATE, 1, 0)
            post(hwnd, WM_NCACTIVATE, 1, 0)
        """.trimIndent()
        assertEquals(
            listOf("SendInput", "SetForegroundWindow", "SetFocus", "WM_NCACTIVATE", "SendMessage"),
            findViolations(source, postActivatePath),
        )
    }

    @Test
    fun `AC-7 every other file keeps the full list for activation message names`() {
        val source = "post(hwnd, WM_ACTIVATEAPP, 1, 0); post(hwnd, WM_KILLFOCUS, 0, 0)"
        val expected = listOf("WM_ACTIVATEAPP", "WM_KILLFOCUS")
        assertEquals(expected, findViolations(source, "kotlin/platform/windows/PostMessageKeySender.kt"))
        assertEquals(expected, findViolations(source, "kotlin/platform/windows/PostCharKeySender.kt"))
        assertEquals(expected, findViolations(source, "kotlin/platform/windows/FocusHopKeySender.kt"))
        assertEquals(expected, findViolations(source, null))
    }

    @Test
    fun `AC-7 exemption matches the exact path only, not a same-named file elsewhere`() {
        val source = "post(hwnd, WM_SETFOCUS, 0, 0)"
        assertEquals(listOf("WM_SETFOCUS"), findViolations(source, "kotlin/app/PostActivateKeySender.kt"))
        assertEquals(listOf("WM_SETFOCUS"), findViolations(source, "kotlin/platform/windows/XPostActivateKeySender.kt"))
    }

    // --- 002 AC-7: the FocusHopKeySender exemption is exactly this narrow -------

    @Test
    fun `AC-7 FocusHopKeySender may call SendInput and SetForegroundWindow`() {
        val source = """
            private val user32 = User32.INSTANCE
            override fun foregroundWindow(): Long? = user32.GetForegroundWindow()?.let { handleOf(it) }
            override fun requestForeground(windowHandle: Long): Boolean = user32.SetForegroundWindow(hwndOf(windowHandle))
            val sent = user32.SendInput(WinDef.DWORD(2), inputs, inputs[0].size())
        """.trimIndent()
        assertEquals(emptyList(), findViolations(source, focusHopPath))
    }

    @Test
    fun `AC-7 FocusHopKeySender is still forbidden every other injection and focus-changing API`() {
        val source = """
            keybd_event(0x31, 0, 0, 0)
            AllowSetForegroundWindow(ASFW_ANY)
            LockSetForegroundWindow(LSFW_UNLOCK)
            AttachThreadInput(mine, theirs, true)
            BringWindowToTop(hwnd)
            SwitchToThisWindow(hwnd, true)
            ShowWindow(hwnd, SW_RESTORE)
            SetFocus(hwnd)
            SetActiveWindow(hwnd)
            SystemParametersInfo(SPI_SETFOREGROUNDLOCKTIMEOUT, 0, 0, 0)
            post(hwnd, WM_ACTIVATE, 1, 0)
            SendMessageW(hwnd, WM_SETFOCUS, 0, 0)
            val r = java.awt.Robot()
        """.trimIndent()
        assertEquals(
            listOf(
                "keybd_event",
                "Robot",
                "AllowSetForegroundWindow",
                "LockSetForegroundWindow",
                "SetActiveWindow",
                "SetFocus",
                "BringWindowToTop",
                "SwitchToThisWindow",
                "AttachThreadInput",
                "ShowWindow",
                "SPI_SETFOREGROUNDLOCKTIMEOUT",
                "WM_ACTIVATE",
                "WM_SETFOCUS",
                "SendMessage",
            ),
            findViolations(source, focusHopPath),
        )
    }

    @Test
    fun `AC-7 every other file keeps the ban on SendInput and SetForegroundWindow`() {
        val source = "user32.SetForegroundWindow(hwnd); user32.SendInput(WinDef.DWORD(2), inputs, size)"
        val expected = listOf("SendInput", "SetForegroundWindow")
        for (path in listOf(
            postActivatePath,
            "kotlin/platform/windows/PostMessageKeySender.kt",
            "kotlin/platform/windows/JnaForegroundControl.kt",
            "kotlin/platform/windows/JnaWindowSystem.kt",
            "kotlin/core/FocusHopPlan.kt",
            "kotlin/platform/ForegroundControl.kt",
            "kotlin/app/SpikeCli.kt",
            "kotlin/app/SpikeMain.kt",
        )) {
            assertEquals(expected, findViolations(source, path), path)
        }
        assertEquals(expected, findViolations(source, null))
    }

    @Test
    fun `AC-7 FocusHopKeySender exemption matches the exact path only, not a same-named file elsewhere`() {
        val source = "user32.SetForegroundWindow(hwnd)"
        val expected = listOf("SetForegroundWindow")
        assertEquals(expected, findViolations(source, "kotlin/app/FocusHopKeySender.kt"))
        assertEquals(expected, findViolations(source, "kotlin/core/FocusHopKeySender.kt"))
        assertEquals(expected, findViolations(source, "kotlin/platform/windows/XFocusHopKeySender.kt"))
        assertEquals(expected, findViolations(source, "kotlin/platform/windows/FocusHopKeySender.java"))
    }

    // --- 002 AC-9: the focus hop needs no hooks, no other-process input queue, no key reading ---

    /** Names the focus-hop file must not use (AC-9, plan.md "no hooks into other processes"). */
    private val focusHopAlsoForbidden = listOf(
        "SetWindowsHookEx",
        "AttachThreadInput",
        "GetAsyncKeyState",
        "GetKeyboardState",
        "GetKeyState",
        "RegisterRawInputDevices",
        "GetRawInputData",
    )

    @Test
    fun `AC-9 FocusHopKeySender installs no hooks and reads no keyboard state`() {
        val file = File(mainSources, focusHopPath)
        assertTrue(file.isFile, "Missing ${file.absolutePath}")
        val code = stripComments(file.readText())
        val found = focusHopAlsoForbidden.filter { Regex("\\b${Regex.escape(it)}[AW]?\\b").containsMatchIn(code) }
        assertEquals(emptyList(), found, "Forbidden in ${file.path}")
    }
}
