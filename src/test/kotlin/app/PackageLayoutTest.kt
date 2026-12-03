package app

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * T-1: package layout from CLAUDE.md, checked by scanning `src/main/kotlin`.
 *
 * Packages: `core`, `platform`, `platform.windows`, `app` (as top-level
 * packages, matching `app.SpikeMain` in plan.md).
 * Boundaries: only `platform.windows` may import `com.sun.jna`;
 * `core` must not depend on `platform.windows` or `app`.
 */
class PackageLayoutTest {

    private val mainKotlin = File("src/main/kotlin")

    private val requiredPackages = listOf("core", "platform", "platform.windows", "app")

    private fun sourceFiles(): List<File> {
        assertTrue(mainKotlin.isDirectory, "Missing ${mainKotlin.absolutePath}")
        return mainKotlin.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private fun packageOf(file: File): String =
        file.useLines { lines ->
            lines.map { it.trim() }
                .firstOrNull { it.startsWith("package ") }
                ?.removePrefix("package ")?.trim()?.removeSuffix(";")
                .orEmpty()
        }

    private fun imports(file: File): List<String> =
        file.readLines().map { it.trim() }
            .filter { it.startsWith("import ") }
            .map { it.removePrefix("import ").trim() }

    @Test
    fun `T-1 every package from CLAUDE md has a source directory with Kotlin sources`() {
        val files = sourceFiles()
        for (pkg in requiredPackages) {
            val dir = File(mainKotlin, pkg.replace('.', '/'))
            val declared = files.filter { packageOf(it) == pkg && it.parentFile.canonicalFile == dir.canonicalFile }
            assertTrue(
                declared.isNotEmpty(),
                "Expected at least one .kt file declaring 'package $pkg' in ${dir.path}",
            )
        }
    }

    @Test
    fun `T-1 only platform windows imports com sun jna`() {
        val offenders = sourceFiles().filter { f ->
            val pkg = packageOf(f)
            pkg != "platform.windows" && !pkg.startsWith("platform.windows.") &&
                imports(f).any { it.startsWith("com.sun.jna") }
        }
        if (offenders.isNotEmpty()) fail("com.sun.jna imported outside platform.windows: ${offenders.map { it.path }}")
    }

    @Test
    fun `T-1 core does not depend on platform windows or app`() {
        val offenders = sourceFiles().filter { f ->
            val pkg = packageOf(f)
            (pkg == "core" || pkg.startsWith("core.")) &&
                imports(f).any { it.startsWith("platform.windows") || it.startsWith("app.") }
        }
        if (offenders.isNotEmpty()) fail("core depends on platform.windows or app: ${offenders.map { it.path }}")
    }
}
