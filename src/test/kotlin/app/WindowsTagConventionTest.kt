package app

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

/**
 * T-1: tests tagged `windows` are excluded unless `-PincludeWindowsTests` is set.
 *
 * This test only passes on Windows. On a non-Windows runner it must be
 * skipped by the build's tag filter; if it ever runs and fails there, the
 * `windows` tag exclusion is not wired up. CI runs on Windows with
 * `-PincludeWindowsTests`, where it runs and passes.
 */
class WindowsTagConventionTest {

    @Test
    @Tag("windows")
    fun `T-1 windows-tagged tests only run on Windows when included`() {
        val os = System.getProperty("os.name").orEmpty()
        assertTrue(
            os.startsWith("Windows", ignoreCase = true),
            "A @Tag(\"windows\") test ran on '$os'; the windows tag must be excluded unless -PincludeWindowsTests is set",
        )
    }
}
