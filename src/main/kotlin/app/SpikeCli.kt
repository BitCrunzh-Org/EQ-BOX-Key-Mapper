package app

import core.DeliveryMethod
import core.DeliveryResult
import core.EqInstance
import core.InstanceDiscovery
import core.SelectionResult
import core.TargetSelection
import core.TargetValidator
import core.VirtualKey
import org.slf4j.LoggerFactory
import platform.BackgroundKeySender
import platform.EqInstanceProvider
import platform.WindowSystem

/**
 * Phase 0 spike flow (spec 001, AC-1 … AC-8): list EQ processes and their
 * top-level windows, read one list index, read one delivery method name
 * (spec 002, AC-1), revalidate the chosen window, send the `1` key to it with
 * the chosen method's sender and report the [DeliveryResult].
 *
 * A method without an entry in [senders] is reported as
 * [DeliveryResult.UNSUPPORTED_INPUT_METHOD]; nothing is sent and no other
 * method is used instead (technical design §4.4).
 *
 * Runs once. No re-prompt on invalid input. Only the fixed spike key
 * (`0x31`) is ever sent or logged; user input is never logged (spec §11).
 */
class SpikeCli(
    private val provider: EqInstanceProvider,
    windowSystem: WindowSystem,
    private val senders: Map<DeliveryMethod, BackgroundKeySender>,
    private val input: () -> String?,
    private val output: Appendable,
    private val executableName: String = InstanceDiscovery.DEFAULT_EXECUTABLE_NAME,
    private val beforeSend: () -> Unit = {},
) {
    private val validator = TargetValidator(windowSystem)

    /** Returns the [DeliveryResult], or null when no send was attempted. */
    fun run(): DeliveryResult? {
        val processes = provider.findProcesses()
        if (processes.isEmpty()) {
            line("No EQ process found with executable name \"$executableName\".")
            return null
        }

        line("EQ processes matching \"$executableName\":")
        var index = 0
        for (process in processes) {
            line("Process pid=${process.processId} start=${process.processStartTime} path=${process.executablePath ?: "<unknown>"}")
            if (process.windows.isEmpty()) line("  (no top-level windows)")
            for (w in process.windows) {
                line(
                    "[${index++}] pid=${w.processId} start=${w.processStartTime} " +
                        "hwnd=0x${w.windowHandle.toString(16).uppercase()} visible=${w.visible} " +
                        "foreground=${w.foreground} title=\"${w.windowTitle}\"",
                )
            }
        }

        val candidates = InstanceDiscovery.instances(processes)
        if (candidates.isEmpty()) {
            line("No top-level windows to send to. Nothing sent.")
            return null
        }

        output.append("Enter the index of the target window (0-${candidates.size - 1}): ")
        val target = when (val selection = TargetSelection.select(input(), candidates)) {
            is SelectionResult.Rejected -> {
                line("")
                line("Input rejected: ${selection.reason}. Nothing sent.")
                return null
            }
            is SelectionResult.Selected -> selection.target
        }

        output.append("Enter the delivery method (${DeliveryMethod.entries.joinToString(", ") { it.cliName }}): ")
        val method = DeliveryMethod.parse(input())
        if (method == null) {
            line("")
            line("Input rejected: unknown delivery method. Nothing sent.")
            return null
        }

        val sender = senders[method]
        if (sender == null) {
            val result = DeliveryResult.UNSUPPORTED_INPUT_METHOD
            report(target, method, result)
            line("Method ${method.cliName} is not available in this build. Nothing sent.")
            return result
        }

        beforeSend()

        val result = validator.sendIfStillValid(target) { sender.sendKey(it, SPIKE_KEY) }
        report(target, method, result)
        return result
    }

    private fun report(target: EqInstance, method: DeliveryMethod, result: DeliveryResult) {
        val hwnd = "0x" + target.windowHandle.toString(16).uppercase()
        log.info("Spike send: method={} pid={} hwnd={} result={}", method.cliName, target.processId, hwnd, result)
        line("Result: ${result.name} method=${method.cliName} (pid=${target.processId} hwnd=$hwnd)")
        when (result) {
            DeliveryResult.API_CALL_SUCCEEDED -> line(
                "Note: API_CALL_SUCCEEDED only means Windows accepted the API calls. " +
                    "It does not prove the game acted on the key; check the client yourself.",
            )
            DeliveryResult.TARGET_NO_LONGER_VALID -> line(
                "The selected window no longer exists or belongs to a different process. Nothing sent.",
            )
            else -> Unit
        }
    }

    private fun line(text: String) {
        output.append(text).append('\n')
    }

    private companion object {
        val SPIKE_KEY = VirtualKey(0x31)
        val log = LoggerFactory.getLogger(SpikeCli::class.java)
    }
}
