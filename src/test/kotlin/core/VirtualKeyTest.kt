package core

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * T-6 / AC-5: the spike sends virtual key `0x31` (`1`). Technical design §6
 * has `BackgroundKeySender.sendKey(instance, key: Key)`; for the spike the
 * key is only a Windows virtual-key code. This is deliberately not the
 * Phase 1 mapping model (no chords, modifiers or names).
 *
 * Assumed API:
 * ```
 * package core
 * data class VirtualKey(val code: Int)   // require(code in 0x01..0xFE)
 * ```
 * Valid Windows virtual-key codes are 0x01..0xFE; 0x00 and 0xFF are not keys.
 */
class VirtualKeyTest {

    @Test
    fun `AC-5 virtual key 0x31 holds its code`() {
        assertEquals(0x31, VirtualKey(0x31).code)
    }

    @Test
    fun `AC-5 virtual keys with the same code are equal`() {
        assertEquals(VirtualKey(0x31), VirtualKey(0x31))
    }

    @Test
    fun `AC-5 lowest and highest valid virtual-key codes are accepted`() {
        assertEquals(0x01, VirtualKey(0x01).code)
        assertEquals(0xFE, VirtualKey(0xFE).code)
    }

    @Test
    fun `AC-5 virtual-key code 0 is rejected`() {
        assertFailsWith<IllegalArgumentException> { VirtualKey(0x00) }
    }

    @Test
    fun `AC-5 virtual-key codes outside 0x01 to 0xFE are rejected`() {
        assertFailsWith<IllegalArgumentException> { VirtualKey(0xFF) }
        assertFailsWith<IllegalArgumentException> { VirtualKey(0x100) }
        assertFailsWith<IllegalArgumentException> { VirtualKey(-1) }
    }
}
