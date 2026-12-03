package core

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Spec 002, T-1 / AC-1: the user chooses a delivery method by name
 * (plan.md: `core.DeliveryMethod`, "Enum of the five method names; parsing
 * rejects unknown input").
 *
 * Assumed API (package `core`, pure Kotlin):
 * ```
 * enum class DeliveryMethod(val cliName: String) {
 *     POST("post"),                    // Phase 0 method, unchanged
 *     POST_ACTIVATE("post-activate"),
 *     POST_DIEMWIN("post-diemwin"),
 *     POST_CHAR("post-char"),
 *     FOCUS_HOP("focus-hop");
 *
 *     companion object {
 *         /** The method whose [cliName] equals [input] after trimming surrounding
 *          *  whitespace, ignoring case; null for anything else (null, blank,
 *          *  unknown, partial, enum constant names, indices). */
 *         fun parse(input: String?): DeliveryMethod?
 *     }
 * }
 * ```
 */
class DeliveryMethodTest {

    @Test
    fun `002 AC-1 there are exactly the five methods named in the spec`() {
        assertEquals(
            listOf("post", "post-activate", "post-diemwin", "post-char", "focus-hop"),
            DeliveryMethod.entries.map { it.cliName },
        )
    }

    @Test
    fun `002 AC-1 each method name maps to its enum value`() {
        assertEquals(DeliveryMethod.POST, DeliveryMethod.parse("post"))
        assertEquals(DeliveryMethod.POST_ACTIVATE, DeliveryMethod.parse("post-activate"))
        assertEquals(DeliveryMethod.POST_DIEMWIN, DeliveryMethod.parse("post-diemwin"))
        assertEquals(DeliveryMethod.POST_CHAR, DeliveryMethod.parse("post-char"))
        assertEquals(DeliveryMethod.FOCUS_HOP, DeliveryMethod.parse("focus-hop"))
    }

    @Test
    fun `002 AC-1 every method round-trips through its cli name`() {
        for (method in DeliveryMethod.entries) {
            assertEquals(method, DeliveryMethod.parse(method.cliName), "round-trip failed for $method")
        }
    }

    @Test
    fun `002 AC-1 surrounding whitespace is ignored`() {
        assertEquals(DeliveryMethod.FOCUS_HOP, DeliveryMethod.parse("  focus-hop \t"))
        assertEquals(DeliveryMethod.POST, DeliveryMethod.parse("post\n"))
    }

    @Test
    fun `002 AC-1 method names are matched case-insensitively`() {
        assertEquals(DeliveryMethod.POST, DeliveryMethod.parse("POST"))
        assertEquals(DeliveryMethod.POST_DIEMWIN, DeliveryMethod.parse("Post-DIEmWin"))
    }

    @Test
    fun `002 AC-1 rejects null input`() {
        assertNull(DeliveryMethod.parse(null))
    }

    @Test
    fun `002 AC-1 rejects empty and blank input`() {
        assertNull(DeliveryMethod.parse(""))
        assertNull(DeliveryMethod.parse("   "))
    }

    @Test
    fun `002 AC-1 rejects unknown method names`() {
        for (input in listOf("sendinput", "send-input", "keybd_event", "hook", "postx", "focus")) {
            assertNull(DeliveryMethod.parse(input), "'$input' must be rejected")
        }
    }

    @Test
    fun `002 AC-1 rejects prefixes and names with extra text`() {
        for (input in listOf("pos", "post-", "post-activat", "post activate", "post-char!", "post post", "focus-hop1")) {
            assertNull(DeliveryMethod.parse(input), "'$input' must be rejected")
        }
    }

    @Test
    fun `002 AC-1 rejects enum constant names that are not cli names`() {
        for (input in listOf("POST_ACTIVATE", "post_activate", "FOCUS_HOP", "focushop", "POST_CHAR")) {
            assertNull(DeliveryMethod.parse(input), "'$input' must be rejected")
        }
    }

    @Test
    fun `002 AC-1 rejects list indices and ordinals, methods are chosen by name`() {
        for (input in listOf("0", "1", "4", "-1")) {
            assertNull(DeliveryMethod.parse(input), "'$input' must be rejected")
        }
    }
}
