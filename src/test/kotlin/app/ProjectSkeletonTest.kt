package app

import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * T-1 Project skeleton (specs/001-feasibility-spike/tasks.md).
 * T-1 covers no acceptance criteria directly; these tests check the
 * skeleton's observable properties: the toolchain runs JUnit 5 + kotlin.test,
 * and SLF4J/Logback and JNA are on the classpath.
 */
class ProjectSkeletonTest {

    @Test
    fun `T-1 placeholder test runs with JUnit 5 and kotlin test`() {
        assertEquals(2, 1 + 1)
    }

    @Test
    fun `T-1 SLF4J is bound to Logback`() {
        val factory = LoggerFactory.getILoggerFactory()
        assertTrue(
            factory.javaClass.name.startsWith("ch.qos.logback."),
            "Expected Logback as SLF4J backend, got ${factory.javaClass.name}",
        )
    }

    @Test
    fun `T-1 JNA is on the classpath`() {
        // Loaded by name so that no test or production source outside
        // platform.windows needs to import com.sun.jna.
        Class.forName("com.sun.jna.Native", false, javaClass.classLoader)
    }
}
