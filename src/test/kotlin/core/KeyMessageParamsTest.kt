package core

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * T-3 / AC-5: `WM_KEYDOWN` then `WM_KEYUP` for virtual key `0x31` (`1`) with a
 * correctly constructed `lParam`: repeat count 1, scan code from
 * `MapVirtualKey`, transition bits set for key-up (spec.md AC-5, plan.md,
 * technical design §4.4).
 *
 * The scan code is looked up by `platform.windows` later (T-6); here it is an
 * input. Standard Win32 keystroke-message `lParam` layout:
 *  - bits 0-15  repeat count (1)
 *  - bits 16-23 scan code
 *  - bit 24     extended-key flag
 *  - bits 25-28 reserved (0)
 *  - bit 29     context code (0 for WM_KEYDOWN / WM_KEYUP)
 *  - bit 30     previous key state (0 for key-down, 1 for key-up)
 *  - bit 31     transition state (0 for key-down, 1 for key-up)
 *
 * Assumed API (plan.md names the type but not the signature):
 * ```
 * package core
 * object KeyMessageParams {
 *     fun keyDownLParam(scanCode: Int, extended: Boolean = false): Long
 *     fun keyUpLParam(scanCode: Int, extended: Boolean = false): Long
 * }
 * ```
 * The result is the unsigned 32-bit value held in a non-negative `Long`
 * (e.g. key-up for scan code 0x02 is `0xC0020001L`, not sign-extended).
 * A scan code outside 0..0xFF throws `IllegalArgumentException`.
 */
class KeyMessageParamsTest {

    /** US-layout set-1 scan code for the `1` key (VK 0x31). */
    private val scanCodeFor1 = 0x02

    private fun bit(value: Long, index: Int): Boolean = (value ushr index) and 1L == 1L

    // --- Exact values for the spike key ------------------------------------

    @Test
    fun `AC-5 key-down lParam for key 1 is 0x00020001`() {
        assertEquals(0x0002_0001L, KeyMessageParams.keyDownLParam(scanCodeFor1))
    }

    @Test
    fun `AC-5 key-up lParam for key 1 is 0xC0020001`() {
        assertEquals(0xC002_0001L, KeyMessageParams.keyUpLParam(scanCodeFor1))
    }

    // --- Repeat count -------------------------------------------------------

    @Test
    fun `AC-5 key-down repeat count is 1`() {
        val lParam = KeyMessageParams.keyDownLParam(scanCodeFor1)
        assertEquals(1L, lParam and 0xFFFFL)
    }

    @Test
    fun `AC-5 key-up repeat count is 1`() {
        val lParam = KeyMessageParams.keyUpLParam(scanCodeFor1)
        assertEquals(1L, lParam and 0xFFFFL)
    }

    // --- Scan code ----------------------------------------------------------

    @Test
    fun `AC-5 scan code is placed in bits 16-23 for key-down`() {
        val lParam = KeyMessageParams.keyDownLParam(0x2C)
        assertEquals(0x2CL, (lParam ushr 16) and 0xFFL)
    }

    @Test
    fun `AC-5 scan code is placed in bits 16-23 for key-up`() {
        val lParam = KeyMessageParams.keyUpLParam(0x2C)
        assertEquals(0x2CL, (lParam ushr 16) and 0xFFL)
    }

    @Test
    fun `AC-5 every byte scan code round-trips through bits 16-23 without touching other fields`() {
        for (scan in 0..0xFF) {
            val down = KeyMessageParams.keyDownLParam(scan)
            val up = KeyMessageParams.keyUpLParam(scan)
            assertEquals(scan.toLong() shl 16 or 1L, down, "key-down for scan 0x%02X".format(scan))
            assertEquals(
                0xC000_0000L or (scan.toLong() shl 16) or 1L,
                up,
                "key-up for scan 0x%02X".format(scan),
            )
        }
    }

    @Test
    fun `AC-5 highest scan code 0xFF does not spill into the extended flag`() {
        assertEquals(false, bit(KeyMessageParams.keyDownLParam(0xFF), 24))
        assertEquals(false, bit(KeyMessageParams.keyUpLParam(0xFF), 24))
    }

    @Test
    fun `AC-5 negative scan code is rejected`() {
        assertFailsWith<IllegalArgumentException> { KeyMessageParams.keyDownLParam(-1) }
        assertFailsWith<IllegalArgumentException> { KeyMessageParams.keyUpLParam(-1) }
    }

    @Test
    fun `AC-5 scan code wider than 8 bits is rejected`() {
        assertFailsWith<IllegalArgumentException> { KeyMessageParams.keyDownLParam(0x100) }
        assertFailsWith<IllegalArgumentException> { KeyMessageParams.keyUpLParam(0x100) }
        // An E0-prefixed MAPVK_VK_TO_VSC_EX value must be passed as scan byte + extended flag.
        assertFailsWith<IllegalArgumentException> { KeyMessageParams.keyDownLParam(0xE01D) }
    }

    // --- Extended flag ------------------------------------------------------

    @Test
    fun `AC-5 extended flag is clear by default`() {
        assertEquals(false, bit(KeyMessageParams.keyDownLParam(scanCodeFor1), 24))
        assertEquals(false, bit(KeyMessageParams.keyUpLParam(scanCodeFor1), 24))
    }

    @Test
    fun `AC-5 extended flag sets bit 24 only`() {
        val scan = 0x1D
        assertEquals(
            KeyMessageParams.keyDownLParam(scan) or (1L shl 24),
            KeyMessageParams.keyDownLParam(scan, extended = true),
        )
        assertEquals(
            KeyMessageParams.keyUpLParam(scan) or (1L shl 24),
            KeyMessageParams.keyUpLParam(scan, extended = true),
        )
    }

    // --- Context code and reserved bits ------------------------------------

    @Test
    fun `AC-5 context code bit 29 is clear for key-down and key-up`() {
        assertEquals(false, bit(KeyMessageParams.keyDownLParam(scanCodeFor1), 29))
        assertEquals(false, bit(KeyMessageParams.keyUpLParam(scanCodeFor1), 29))
        assertEquals(false, bit(KeyMessageParams.keyDownLParam(scanCodeFor1, extended = true), 29))
        assertEquals(false, bit(KeyMessageParams.keyUpLParam(scanCodeFor1, extended = true), 29))
    }

    @Test
    fun `AC-5 reserved bits 25-28 are clear`() {
        val reservedMask = 0xFL shl 25
        for (extended in listOf(false, true)) {
            assertEquals(0L, KeyMessageParams.keyDownLParam(0xFF, extended) and reservedMask)
            assertEquals(0L, KeyMessageParams.keyUpLParam(0xFF, extended) and reservedMask)
        }
    }

    // --- Previous key state and transition state ---------------------------

    @Test
    fun `AC-5 key-down has previous-state bit 30 clear`() {
        assertEquals(false, bit(KeyMessageParams.keyDownLParam(scanCodeFor1), 30))
    }

    @Test
    fun `AC-5 key-down has transition bit 31 clear`() {
        assertEquals(false, bit(KeyMessageParams.keyDownLParam(scanCodeFor1), 31))
    }

    @Test
    fun `AC-5 key-up has previous-state bit 30 set`() {
        assertTrue(bit(KeyMessageParams.keyUpLParam(scanCodeFor1), 30))
    }

    @Test
    fun `AC-5 key-up has transition bit 31 set`() {
        assertTrue(bit(KeyMessageParams.keyUpLParam(scanCodeFor1), 31))
    }

    @Test
    fun `AC-5 key-up differs from key-down only in bits 30 and 31`() {
        for (extended in listOf(false, true)) {
            val down = KeyMessageParams.keyDownLParam(scanCodeFor1, extended)
            val up = KeyMessageParams.keyUpLParam(scanCodeFor1, extended)
            assertEquals(0xC000_0000L, down xor up)
        }
    }

    // --- Representation -----------------------------------------------------

    @Test
    fun `AC-5 lParam is an unsigned 32-bit value, not sign-extended`() {
        val up = KeyMessageParams.keyUpLParam(0xFF, extended = true)
        assertTrue(up >= 0L, "lParam must not be negative: $up")
        assertEquals(0L, up ushr 32, "bits above 31 must be clear: 0x%X".format(up))
        val down = KeyMessageParams.keyDownLParam(0xFF, extended = true)
        assertEquals(0L, down ushr 32, "bits above 31 must be clear: 0x%X".format(down))
    }
}
