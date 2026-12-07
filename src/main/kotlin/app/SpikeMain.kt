package app

import core.DeliveryMethod
import core.InstanceDiscovery
import platform.windows.DiEmWinKeySender
import platform.windows.FocusHopKeySender
import platform.windows.JnaEqInstanceProvider
import platform.windows.JnaWindowSystem
import platform.windows.PostActivateKeySender
import platform.windows.PostCharKeySender
import platform.windows.PostMessageKeySender

/**
 * Entry point of the Phase 0 spike (`./gradlew run`). Wires the Windows
 * implementations into [SpikeCli]. Optional first argument: EQ executable
 * name (default `eqgame.exe`).
 */
object SpikeMain {
    private const val COUNTDOWN_SECONDS = 5

    /** First CLI argument if present and not blank, else "eqgame.exe". */
    fun executableName(args: Array<String>): String =
        args.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: InstanceDiscovery.DEFAULT_EXECUTABLE_NAME

    @JvmStatic
    fun main(args: Array<String>) {
        val exe = executableName(args)
        SpikeCli(
            provider = JnaEqInstanceProvider(exe),
            windowSystem = JnaWindowSystem(),
            senders = mapOf(
                DeliveryMethod.POST to PostMessageKeySender(),
                DeliveryMethod.POST_ACTIVATE to PostActivateKeySender(),
                DeliveryMethod.POST_DIEMWIN to DiEmWinKeySender(),
                DeliveryMethod.POST_CHAR to PostCharKeySender(),
                DeliveryMethod.FOCUS_HOP to FocusHopKeySender(),
            ),
            input = ::readlnOrNull,
            output = System.out,
            executableName = exe,
            beforeSend = ::countdown,
        ).run()
    }

    /** Gives the owner time to click into the OTHER client so the target is in the background. */
    private fun countdown() {
        println("Click into your OTHER EQ client now, so the selected one is in the background.")
        print("Sending in ")
        for (s in COUNTDOWN_SECONDS downTo 1) {
            print("$s..")
            System.out.flush()
            Thread.sleep(1_000)
        }
        println()
    }
}
