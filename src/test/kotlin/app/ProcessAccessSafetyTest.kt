package app

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * T-5 / AC-8: the tool runs without administrator rights and does not touch
 * EQ process memory (spec.md AC-8, technical design §11).
 *
 * Static check over `src/main/kotlin`: discovery may open processes only with
 * `PROCESS_QUERY_LIMITED_INFORMATION`. Memory access, remote threads,
 * VM/all-access rights, the full `PROCESS_QUERY_INFORMATION` right (fails
 * against elevated processes and invites wider access) and privilege
 * elevation APIs must not appear in code. Comments are stripped first so KDoc
 * that names a forbidden API ("never calls ReadProcessMemory") does not cause
 * a false positive. String literals are still scanned, since JNA can bind
 * functions by name.
 */
class ProcessAccessSafetyTest {

    private val mainKotlin = File("src/main/kotlin")

    private val forbidden = listOf(
        // process memory
        "ReadProcessMemory",
        "WriteProcessMemory",
        "VirtualAllocEx",
        "VirtualProtectEx",
        "VirtualQueryEx",
        "NtReadVirtualMemory",
        "NtWriteVirtualMemory",
        "Toolhelp32ReadProcessMemory",
        // injection
        "CreateRemoteThread",
        "CreateRemoteThreadEx",
        "LoadLibrary",
        "SetWindowsHookEx.*WH_GETMESSAGE",
        // access rights broader than PROCESS_QUERY_LIMITED_INFORMATION
        "PROCESS_VM_READ",
        "PROCESS_VM_WRITE",
        "PROCESS_VM_OPERATION",
        "PROCESS_ALL_ACCESS",
        "PROCESS_CREATE_THREAD",
        "PROCESS_DUP_HANDLE",
        "PROCESS_QUERY_INFORMATION",
        // elevation
        "AdjustTokenPrivileges",
        "SeDebugPrivilege",
        "SE_DEBUG_NAME",
        "requireAdministrator",
    )

    private fun stripComments(source: String): String =
        source
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
            .lines()
            .joinToString("\n") { line -> line.replace(Regex("//.*$"), "") }

    private fun findViolations(source: String): List<String> {
        val code = stripComments(source)
        return forbidden.filter { Regex("\\b$it\\b").containsMatchIn(code) }
    }

    @Test
    fun `AC-8 main sources use no process-memory, injection, broad access-right or elevation APIs`() {
        assertTrue(mainKotlin.isDirectory, "Missing ${mainKotlin.absolutePath}")
        val offenders = mainKotlin.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .mapNotNull { f -> findViolations(f.readText()).takeIf { it.isNotEmpty() }?.let { "${f.path}: $it" } }
            .toList()
        assertTrue(offenders.isEmpty(), "Forbidden APIs/rights in main sources (AC-8):\n${offenders.joinToString("\n")}")
    }

    @Test
    fun `AC-8 static check flags forbidden APIs in code but not in comments`() {
        // Self-test of the scanner so the check above cannot pass vacuously.
        assertEquals(listOf("ReadProcessMemory"), findViolations("val x = Kernel32.INSTANCE.ReadProcessMemory(h, a, b, 4, null)"))
        assertEquals(listOf("PROCESS_VM_READ"), findViolations("OpenProcess(PROCESS_VM_READ or 0x400, false, pid)"))
        assertEquals(emptyList(), findViolations("/** Never calls ReadProcessMemory. */\nfun f() = 1 // no PROCESS_ALL_ACCESS"))
        assertEquals(emptyList(), findViolations("OpenProcess(WinNT.PROCESS_QUERY_LIMITED_INFORMATION, false, pid)"))
    }
}
