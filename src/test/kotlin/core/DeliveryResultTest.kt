package core

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * T-2 / AC-6: the send result is reported as a `DeliveryResult` value; a
 * successful `PostMessage` is `API_CALL_SUCCEEDED`, never "success" of the
 * in-game action (technical design §6, plan.md).
 *
 * Assumed API: `enum class DeliveryResult` in package `core`.
 */
class DeliveryResultTest {

    @Test
    fun `AC-6 DeliveryResult has exactly the values from the plan`() {
        assertEquals(
            setOf(
                "API_CALL_SUCCEEDED",
                "TARGET_NOT_FOUND",
                "TARGET_NO_LONGER_VALID",
                "UNSUPPORTED_INPUT_METHOD",
                "ERROR",
            ),
            DeliveryResult.entries.map { it.name }.toSet(),
        )
    }

    @Test
    fun `AC-6 an accepted API call is reported as API_CALL_SUCCEEDED`() {
        assertNotNull(DeliveryResult.valueOf("API_CALL_SUCCEEDED"))
        assertEquals("API_CALL_SUCCEEDED", DeliveryResult.API_CALL_SUCCEEDED.name)
    }

    @Test
    fun `AC-6 DeliveryResult has no plain SUCCESS value`() {
        val names = DeliveryResult.entries.map { it.name }
        assertTrue("SUCCESS" !in names, "DeliveryResult must not have SUCCESS: $names")
        assertTrue("SUCCEEDED" !in names, "DeliveryResult must not have SUCCEEDED: $names")
        assertTrue("OK" !in names, "DeliveryResult must not have OK: $names")
    }

    @Test
    fun `AC-6 the only success-like value is qualified as an API call result`() {
        val successLike = DeliveryResult.entries
            .map { it.name }
            .filter { it.contains("SUCC") || it.contains("OK") || it.contains("DELIVERED") }
        assertEquals(listOf("API_CALL_SUCCEEDED"), successLike)
    }

    @Test
    fun `AC-6 TARGET_NO_LONGER_VALID is distinct from TARGET_NOT_FOUND`() {
        assertTrue(DeliveryResult.TARGET_NO_LONGER_VALID != DeliveryResult.TARGET_NOT_FOUND)
    }
}
