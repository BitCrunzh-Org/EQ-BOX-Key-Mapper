package app

import core.DeliveryMethod
import core.DeliveryResult
import core.EqInstance
import core.EqProcess
import core.InstanceDiscovery
import core.VirtualKey
import core.WindowInfo
import org.junit.jupiter.api.Test
import platform.BackgroundKeySender
import platform.EqInstanceProvider
import platform.FakeWindowSystem
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * T-7: the CLI spike flow (spec.md AC-1 … AC-8 end to end; plan.md `app.SpikeMain`
 * "CLI loop: list, choose, validate, send, log").
 *
 * Assumed API (package `app`, no JNA; `SpikeMain` only wires the JNA
 * implementations into [SpikeCli]):
 * ```
 * class SpikeCli(
 *     provider: EqInstanceProvider,
 *     windowSystem: WindowSystem,          // used via core.TargetValidator
 *     senders: Map<DeliveryMethod, BackgroundKeySender>,  // spec 002 T-1: one sender per method;
 *                                          // SpikeMain maps POST to the Phase 0 PostMessageKeySender
 *     input: () -> String?,                // one line per call; null = EOF (SpikeMain passes ::readlnOrNull)
 *     output: Appendable,                  // SpikeMain passes System.out
 *     executableName: String = InstanceDiscovery.DEFAULT_EXECUTABLE_NAME,
 *     beforeSend: () -> Unit = {},         // e.g. countdown so the owner can focus the other client;
 *                                          // runs after selection and BEFORE revalidation
 * ) {
 *     /** Runs once: list, read one selection, read one method name, revalidate,
 *      *  send. Returns the DeliveryResult, or null when no send was attempted
 *      *  (no EQ process, no windows, rejected index or method, EOF). */
 *     fun run(): DeliveryResult?
 * }
 *
 * object SpikeMain {
 *     /** First CLI argument if present and not blank, else "eqgame.exe". */
 *     fun executableName(args: Array<String>): String
 *     @JvmStatic fun main(args: Array<String>)
 * }
 * ```
 *
 * Listing format (one line per top-level window, rows numbered 0-based
 * consecutively across all processes, in [EqInstanceProvider.findProcesses]
 * order; the index is the one accepted by `core.TargetSelection`):
 * ```
 * [<index>] pid=<pid> start=<processStartTime> hwnd=0x<HEX> visible=<true|false> foreground=<true|false> title="<title>"
 * ```
 * Hex digits may be upper or lower case. Other text (headers, the process
 * line, prompts) is free-form; each process's PID must appear even if it has
 * no windows (AC-1).
 *
 * Input order (spec 002 T-1 / AC-1): first line = target index, second line =
 * delivery method name (`core.DeliveryMethod.parse`). The method is asked for
 * only after a valid index; the prompt lists all five method names. A method
 * with no entry in `senders` is reported as `UNSUPPORTED_INPUT_METHOD` and
 * nothing is sent. An unknown method name is rejected like an invalid index:
 * message, no re-prompt, no `beforeSend`, nothing sent, `run()` returns null.
 * The result line names the method that ran.
 *
 * Decisions fixed by these tests:
 *  - Invalid input is rejected with a message and the CLI ends without
 *    sending; it does NOT re-prompt (exactly one selection line is read).
 *  - EOF on input ends cleanly with nothing sent.
 *  - Processes are enumerated once per run, so the index chosen refers to the
 *    row that was listed.
 *  - The printed result is the `DeliveryResult` name plus a note that
 *    `API_CALL_SUCCEEDED` does not prove the game acted on the key; the word
 *    "success"/"successful(ly)" never appears (technical design §6).
 */
class SpikeCliTest {

    // --- fakes ---------------------------------------------------------------

    /** Returns [first] on the first call and [later] (default: same) on every later call. */
    private class FakeProvider(
        private val first: List<EqProcess>,
        private val later: List<EqProcess> = first,
    ) : EqInstanceProvider {
        var calls = 0
            private set

        override fun findProcesses(): List<EqProcess> = if (calls++ == 0) first else later
    }

    private class RecordingSender(private val result: DeliveryResult = DeliveryResult.API_CALL_SUCCEEDED) :
        BackgroundKeySender {
        val sent = mutableListOf<Pair<EqInstance, VirtualKey>>()

        override fun sendKey(instance: EqInstance, key: VirtualKey): DeliveryResult {
            sent += instance to key
            return result
        }
    }

    private class ScriptedInput(vararg lines: String?) : () -> String? {
        private val remaining = ArrayDeque(lines.toList())
        var reads = 0
            private set

        override fun invoke(): String? {
            reads++
            return if (remaining.isEmpty()) null else remaining.removeFirst()
        }
    }

    // --- fixtures ------------------------------------------------------------

    private val pidA = 4100
    private val startA = 133_100_000_000_000_000L
    private val pidB = 4200
    private val startB = 133_200_000_000_000_000L

    private fun window(pid: Int, start: Long, hwnd: Long, title: String, visible: Boolean = true, fg: Boolean = false) =
        WindowInfo(pid, start, hwnd, title, visible, fg)

    private fun process(pid: Int, start: Long, vararg windows: WindowInfo, path: String? = "C:\\EQ\\eqgame.exe") =
        EqProcess(pid, start, "eqgame.exe", path, windows.toList())

    /** Process A: two windows (a hidden helper first, then the game window, foreground).
     *  Process B: one visible background game window. Rows: 0=A/0x1A2B, 1=A/0x3C4D, 2=B/0x5E6F. */
    private fun twoClients(): List<EqProcess> = listOf(
        process(
            pidA, startA,
            window(pidA, startA, 0x1A2BL, "Helper", visible = false),
            window(pidA, startA, 0x3C4DL, "EverQuest A", fg = true),
        ),
        process(pidB, startB, window(pidB, startB, 0x5E6FL, "EverQuest B")),
    )

    private fun instanceOf(pid: Int, start: Long, hwnd: Long, title: String, path: String? = "C:\\EQ\\eqgame.exe") =
        EqInstance(pid, start, hwnd, title, path)

    /** Window system in which every window of [processes] still exists unchanged. */
    private fun liveWindows(processes: List<EqProcess>) = FakeWindowSystem().apply {
        processes.forEach { p -> p.windows.forEach { addWindow(it.windowHandle, p.processId, p.processStartTime) } }
    }

    private class Run(val result: DeliveryResult?, val output: String, val sender: RecordingSender, val input: ScriptedInput)

    private fun runCli(
        processes: List<EqProcess> = twoClients(),
        provider: EqInstanceProvider = FakeProvider(processes),
        windowSystem: FakeWindowSystem = liveWindows(processes),
        sender: RecordingSender = RecordingSender(),
        senders: Map<DeliveryMethod, BackgroundKeySender> = mapOf(DeliveryMethod.POST to sender),
        input: ScriptedInput,
        executableName: String = InstanceDiscovery.DEFAULT_EXECUTABLE_NAME,
        beforeSend: () -> Unit = {},
    ): Run {
        val out = StringBuilder()
        val result = SpikeCli(
            provider = provider,
            windowSystem = windowSystem,
            senders = senders,
            input = input,
            output = out,
            executableName = executableName,
            beforeSend = beforeSend,
        ).run()
        return Run(result, out.toString(), sender, input)
    }

    private fun rowLine(output: String, index: Int): String {
        val line = output.lines().firstOrNull { it.trimStart().startsWith("[$index]") }
        return assertNotNull(line, "No listing row starting with [$index] in output:\n$output")
    }

    private val successWord = Regex("\\bsuccess(ful|fully)?\\b", RegexOption.IGNORE_CASE)

    // --- AC-1 / AC-2: listing -------------------------------------------------

    @Test
    fun `AC-2 lists every window with index, PID, start time, hex HWND, visible and foreground flags and title`() {
        val run = runCli(input = ScriptedInput(null))
        val expected = listOf(
            Triple(0, Triple(pidA, startA, "1a2b"), Triple("Helper", false, false)),
            Triple(1, Triple(pidA, startA, "3c4d"), Triple("EverQuest A", true, true)),
            Triple(2, Triple(pidB, startB, "5e6f"), Triple("EverQuest B", true, false)),
        )
        for ((index, ids, attrs) in expected) {
            val (pid, start, hex) = ids
            val (title, visible, fg) = attrs
            val line = rowLine(run.output, index)
            assertTrue("pid=$pid" in line, "row $index lacks pid=$pid: $line")
            assertTrue("start=$start" in line, "row $index lacks start=$start: $line")
            assertTrue(Regex("hwnd=0x0*$hex\\b", RegexOption.IGNORE_CASE).containsMatchIn(line), "row $index lacks hwnd=0x$hex: $line")
            assertTrue("visible=$visible" in line, "row $index lacks visible=$visible: $line")
            assertTrue("foreground=$fg" in line, "row $index lacks foreground=$fg: $line")
            assertTrue("title=\"$title\"" in line, "row $index lacks title=\"$title\": $line")
        }
    }

    @Test
    fun `AC-2 lists all windows of a process, not only the first HWND`() {
        val run = runCli(input = ScriptedInput(null))
        val rows = run.output.lines().filter { Regex("^\\s*\\[\\d+]").containsMatchIn(it) }
        assertEquals(3, rows.size, "Expected one row per window (3), got:\n${run.output}")
        assertTrue(rows.count { "pid=$pidA" in it } == 2, "Both windows of PID $pidA must be listed:\n${run.output}")
    }

    @Test
    fun `AC-1 lists a matching process even when it has no top-level windows and sends nothing`() {
        val processes = listOf(process(pidA, startA))
        val run = runCli(processes = processes, input = ScriptedInput("0"))
        assertTrue(pidA.toString() in run.output, "PID $pidA must be listed:\n${run.output}")
        assertNull(run.result)
        assertTrue(run.sender.sent.isEmpty())
    }

    @Test
    fun `AC-1 reports no EQ process found with the configured executable name and sends nothing`() {
        val run = runCli(processes = emptyList(), input = ScriptedInput("0"), executableName = "eqgame-test.exe")
        assertTrue(run.output.contains("no EQ process", ignoreCase = true), "Missing 'no EQ process' message:\n${run.output}")
        assertTrue("eqgame-test.exe" in run.output, "Message should name the executable searched for:\n${run.output}")
        assertNull(run.result)
        assertTrue(run.sender.sent.isEmpty())
        assertEquals(0, run.input.reads, "Must not wait for a selection when there is nothing to select")
    }

    @Test
    fun `AC-1 executable name defaults to eqgame exe`() {
        assertEquals("eqgame.exe", SpikeMain.executableName(emptyArray()))
        assertEquals(InstanceDiscovery.DEFAULT_EXECUTABLE_NAME, SpikeMain.executableName(arrayOf("  ")))
    }

    @Test
    fun `AC-1 executable name is configurable by the first command-line argument`() {
        assertEquals("eqgame-beta.exe", SpikeMain.executableName(arrayOf("eqgame-beta.exe")))
    }

    // --- AC-3: selection ------------------------------------------------------

    private fun assertRejectedWithoutSend(vararg lines: String?) {
        val run = runCli(input = ScriptedInput(*lines))
        assertNull(run.result, "Rejected input must not produce a send result")
        assertTrue(run.sender.sent.isEmpty(), "Nothing may be sent on rejected input")
        assertEquals(1, run.input.reads, "Rejected input ends the run; it must not re-prompt")
        val afterListing = run.output.substringAfter(rowLine(run.output, 2))
        assertTrue(afterListing.isNotBlank(), "A rejection message must be printed:\n${run.output}")
    }

    @Test
    fun `AC-3 rejects an out-of-range index without sending`() = assertRejectedWithoutSend("3", "1")

    @Test
    fun `AC-3 rejects a negative index without sending`() = assertRejectedWithoutSend("-1", "1")

    @Test
    fun `AC-3 rejects non-numeric input without sending`() = assertRejectedWithoutSend("one", "1")

    @Test
    fun `AC-3 rejects blank input without sending`() = assertRejectedWithoutSend("   ", "1")

    @Test
    fun `AC-3 EOF on input ends cleanly without sending`() = assertRejectedWithoutSend(null)

    @Test
    fun `AC-3 selection by list index sends to the listed window, including a non-first window`() {
        val run = runCli(input = ScriptedInput("1", "post"))
        assertEquals(listOf(instanceOf(pidA, startA, 0x3C4DL, "EverQuest A")), run.sender.sent.map { it.first })
    }

    @Test
    fun `AC-3 index refers to the row that was listed even if the process list changes afterwards`() {
        val listed = twoClients()
        val changed = listOf(listed[1], listed[0]) // a second enumeration would reorder the rows
        val run = runCli(
            processes = listed,
            provider = FakeProvider(listed, changed),
            input = ScriptedInput("2", "post"),
        )
        assertEquals(listOf(instanceOf(pidB, startB, 0x5E6FL, "EverQuest B")), run.sender.sent.map { it.first })
    }

    // --- AC-4: revalidation ---------------------------------------------------

    @Test
    fun `AC-4 reports TARGET_NO_LONGER_VALID and sends nothing when the window has closed`() {
        val processes = twoClients()
        val ws = liveWindows(processes).apply { windowOwners.remove(0x5E6FL) }
        val run = runCli(processes = processes, windowSystem = ws, input = ScriptedInput("2", "post"))
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, run.result)
        assertTrue("TARGET_NO_LONGER_VALID" in run.output, run.output)
        assertTrue(run.sender.sent.isEmpty())
    }

    @Test
    fun `AC-4 reports TARGET_NO_LONGER_VALID when the process restarted with the same PID`() {
        val processes = twoClients()
        val ws = liveWindows(processes).apply { processStartTimes[pidB] = startB + 1 }
        val run = runCli(processes = processes, windowSystem = ws, input = ScriptedInput("2", "post"))
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, run.result)
        assertTrue(run.sender.sent.isEmpty())
    }

    @Test
    fun `AC-4 reports TARGET_NO_LONGER_VALID when the HWND now belongs to another process`() {
        val processes = twoClients()
        val ws = liveWindows(processes).apply { windowOwners[0x5E6FL] = pidA }
        val run = runCli(processes = processes, windowSystem = ws, input = ScriptedInput("2", "post"))
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, run.result)
        assertTrue(run.sender.sent.isEmpty())
    }

    @Test
    fun `AC-4 revalidates after the pre-send delay, so a window closed during the countdown is not sent to`() {
        val processes = twoClients()
        val ws = liveWindows(processes)
        val run = runCli(
            processes = processes,
            windowSystem = ws,
            input = ScriptedInput("2", "post"),
            beforeSend = { ws.windowOwners.remove(0x5E6FL) },
        )
        assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, run.result)
        assertTrue(run.sender.sent.isEmpty())
    }

    // --- AC-5 / AC-6: send and report ----------------------------------------

    @Test
    fun `AC-5 a valid selection sends virtual key 0x31 exactly once to the chosen instance`() {
        val run = runCli(input = ScriptedInput("2", "post"))
        assertEquals(
            listOf(instanceOf(pidB, startB, 0x5E6FL, "EverQuest B") to VirtualKey(0x31)),
            run.sender.sent,
        )
    }

    @Test
    fun `AC-6 reports API_CALL_SUCCEEDED with a note that it does not prove the game acted on the key`() {
        val run = runCli(input = ScriptedInput("2", "post"))
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, run.result)
        assertTrue("API_CALL_SUCCEEDED" in run.output, run.output)
        assertTrue(run.output.contains("not prove", ignoreCase = true), "Missing 'does not prove' note:\n${run.output}")
    }

    @Test
    fun `AC-6 never reports the send as success`() {
        val run = runCli(input = ScriptedInput("2", "post"))
        assertFalse(successWord.containsMatchIn(run.output), "Output overstates the result:\n${run.output}")
    }

    @Test
    fun `AC-6 reports the sender's DeliveryResult unchanged when the API call fails`() {
        val run = runCli(sender = RecordingSender(DeliveryResult.ERROR), input = ScriptedInput("2", "post"))
        assertEquals(DeliveryResult.ERROR, run.result)
        assertTrue("ERROR" in run.output, run.output)
        assertFalse("API_CALL_SUCCEEDED" in run.output, run.output)
    }

    // --- spec 002 T-1: delivery method choice (AC-1, AC-8) ---------------------

    private val target = instanceOf(pidB, startB, 0x5E6FL, "EverQuest B")
    private val spikeKey = VirtualKey(0x31)

    /** One recording sender per method, so tests can see which one was used. */
    private fun sendersForAllMethods(result: DeliveryResult = DeliveryResult.API_CALL_SUCCEEDED) =
        DeliveryMethod.entries.associateWith { RecordingSender(result) }

    private fun resultLinesNaming(output: String, result: DeliveryResult) =
        output.lines().filter { result.name in it }

    /** True if [line] contains [cliName] as a whole token ("post" does not match "posted" or "post-char"). */
    private fun namesMethod(line: String, cliName: String) =
        Regex("(?<![\\w-])" + Regex.escape(cliName) + "(?![\\w-])", RegexOption.IGNORE_CASE).containsMatchIn(line)

    @Test
    fun `002 AC-1 asks for a delivery method after a valid index and lists all five method names`() {
        val run = runCli(input = ScriptedInput("2", null))
        assertEquals(2, run.input.reads, "Expected one index line and one method line to be read")
        val afterListing = run.output.substringAfter(rowLine(run.output, 2))
        for (name in listOf("post", "post-activate", "post-diemwin", "post-char", "focus-hop")) {
            assertTrue(name in afterListing, "Method prompt must offer '$name':\n${run.output}")
        }
    }

    @Test
    fun `002 AC-1 an invalid index is rejected before a method is asked for`() {
        val run = runCli(input = ScriptedInput("9", "post"))
        assertNull(run.result)
        assertEquals(1, run.input.reads, "The method must not be read after a rejected index")
        assertTrue(run.sender.sent.isEmpty())
    }

    @Test
    fun `002 AC-1 post sends virtual key 0x31 once to the chosen instance through the Phase 0 sender`() {
        val senders = sendersForAllMethods()
        val run = runCli(senders = senders, input = ScriptedInput("2", "post"))
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, run.result)
        assertEquals(listOf(target to spikeKey), senders.getValue(DeliveryMethod.POST).sent)
        for ((method, other) in senders) {
            if (method != DeliveryMethod.POST) assertTrue(other.sent.isEmpty(), "$method sender must not be used for post")
        }
    }

    @Test
    fun `002 AC-1 post reports the Phase 0 sender's result unchanged`() {
        for (expected in listOf(DeliveryResult.ERROR, DeliveryResult.TARGET_NOT_FOUND, DeliveryResult.UNSUPPORTED_INPUT_METHOD)) {
            val run = runCli(sender = RecordingSender(expected), input = ScriptedInput("2", "post"))
            assertEquals(expected, run.result)
            assertTrue(expected.name in run.output, run.output)
            assertFalse("API_CALL_SUCCEEDED" in run.output, run.output)
        }
    }

    @Test
    fun `002 AC-1 the chosen method's sender is used, not the post sender`() {
        val senders = sendersForAllMethods()
        val run = runCli(senders = senders, input = ScriptedInput("2", "post-char"))
        assertEquals(DeliveryResult.API_CALL_SUCCEEDED, run.result)
        assertEquals(listOf(target to spikeKey), senders.getValue(DeliveryMethod.POST_CHAR).sent)
        assertTrue(senders.getValue(DeliveryMethod.POST).sent.isEmpty(), "post sender must not be used for post-char")
    }

    @Test
    fun `002 AC-1 method name is accepted with surrounding whitespace and any case`() {
        val senders = sendersForAllMethods()
        runCli(senders = senders, input = ScriptedInput("2", "  Focus-Hop "))
        assertEquals(listOf(target to spikeKey), senders.getValue(DeliveryMethod.FOCUS_HOP).sent)
    }

    private fun assertMethodRejectedWithoutSend(methodLine: String?) {
        val senders = sendersForAllMethods()
        var beforeSendCalls = 0
        val run = runCli(
            senders = senders,
            input = ScriptedInput("2", methodLine, "post"),
            beforeSend = { beforeSendCalls++ },
        )
        assertNull(run.result, "Rejected method '$methodLine' must not produce a send result")
        for ((method, s) in senders) assertTrue(s.sent.isEmpty(), "Nothing may be sent via $method for '$methodLine'")
        assertEquals(2, run.input.reads, "Rejected method ends the run; it must not re-prompt")
        assertEquals(0, beforeSendCalls, "No pre-send countdown when nothing will be sent")
        assertFalse("API_CALL_SUCCEEDED" in run.output, run.output)
    }

    @Test
    fun `002 AC-1 rejects an unknown method name without sending`() = assertMethodRejectedWithoutSend("sendinput")

    @Test
    fun `002 AC-1 rejects a partial method name without sending`() = assertMethodRejectedWithoutSend("post-")

    @Test
    fun `002 AC-1 rejects an enum constant name instead of the method name without sending`() =
        assertMethodRejectedWithoutSend("POST_ACTIVATE")

    @Test
    fun `002 AC-1 rejects a number instead of a method name without sending`() = assertMethodRejectedWithoutSend("0")

    @Test
    fun `002 AC-1 rejects a blank method without sending`() = assertMethodRejectedWithoutSend("   ")

    @Test
    fun `002 AC-1 EOF instead of a method ends cleanly without sending`() = assertMethodRejectedWithoutSend(null)

    @Test
    fun `002 AC-1 every method revalidates the target before sending`() {
        val processes = twoClients()
        val ws = liveWindows(processes).apply { windowOwners.remove(0x5E6FL) }
        for (method in DeliveryMethod.entries) {
            val senders = sendersForAllMethods()
            val run = runCli(processes = processes, windowSystem = ws, senders = senders, input = ScriptedInput("2", method.cliName))
            assertEquals(DeliveryResult.TARGET_NO_LONGER_VALID, run.result, "method ${method.cliName}")
            for ((m, s) in senders) assertTrue(s.sent.isEmpty(), "Nothing may be sent via $m to a stale target")
        }
    }

    @Test
    fun `002 AC-8 a method without a sender yet reports UNSUPPORTED_INPUT_METHOD and sends nothing`() {
        for (method in DeliveryMethod.entries - DeliveryMethod.POST) {
            val post = RecordingSender()
            val run = runCli(sender = post, input = ScriptedInput("2", method.cliName))
            assertEquals(DeliveryResult.UNSUPPORTED_INPUT_METHOD, run.result, "method ${method.cliName}")
            assertTrue(post.sent.isEmpty(), "${method.cliName} must not fall back to the post sender")
            assertTrue("UNSUPPORTED_INPUT_METHOD" in run.output, run.output)
            assertFalse("API_CALL_SUCCEEDED" in run.output, run.output)
        }
    }

    @Test
    fun `002 AC-1 the result line names the method that ran`() {
        for (method in DeliveryMethod.entries) {
            val run = runCli(senders = sendersForAllMethods(), input = ScriptedInput("2", method.cliName))
            val lines = resultLinesNaming(run.output, DeliveryResult.API_CALL_SUCCEEDED)
            assertTrue(
                lines.any { namesMethod(it, method.cliName) },
                "A line reporting API_CALL_SUCCEEDED must name method ${method.cliName}:\n${run.output}",
            )
        }
    }

    @Test
    fun `002 AC-1 an unsupported method's result line names that method`() {
        val run = runCli(input = ScriptedInput("2", "focus-hop"))
        val lines = resultLinesNaming(run.output, DeliveryResult.UNSUPPORTED_INPUT_METHOD)
        assertTrue(lines.any { namesMethod(it, "focus-hop") }, "Result line must name focus-hop:\n${run.output}")
    }

    @Test
    fun `002 AC-8 every method returns the sender's DeliveryResult unchanged`() {
        for (method in DeliveryMethod.entries) {
            for (expected in DeliveryResult.entries) {
                val run = runCli(senders = sendersForAllMethods(expected), input = ScriptedInput("2", method.cliName))
                assertEquals(expected, run.result, "method ${method.cliName}")
            }
        }
    }

    @Test
    fun `002 AC-8 API_CALL_SUCCEEDED from any method carries the does-not-prove note and never says success`() {
        for (method in DeliveryMethod.entries) {
            val run = runCli(senders = sendersForAllMethods(), input = ScriptedInput("2", method.cliName))
            assertTrue(run.output.contains("not prove", ignoreCase = true), "Missing note for ${method.cliName}:\n${run.output}")
            assertFalse(successWord.containsMatchIn(run.output), "Output overstates the result:\n${run.output}")
        }
    }

    // --- run instructions -----------------------------------------------------

    @Test
    fun `AC-1 to AC-8 README contains run instructions for the spike`() {
        val readme = File("README.md").readText()
        assertTrue(
            "SpikeMain" in readme || "gradlew run" in readme,
            "README.md must explain how to run the spike (SpikeMain / ./gradlew run)",
        )
        assertTrue("results.md" in readme, "README.md must point the owner to results.md for recording the manual test")
        assertTrue("eqgame.exe" in readme, "README.md must mention the default executable name and how to change it")
    }
}
