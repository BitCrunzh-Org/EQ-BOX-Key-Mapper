package core

/**
 * Builds the `lParam` for `WM_KEYDOWN` / `WM_KEYUP` keystroke messages (AC-5).
 *
 * Win32 keystroke `lParam` layout:
 *  - bits 0-15  repeat count (always 1)
 *  - bits 16-23 scan code (from `MapVirtualKey`, looked up by the caller)
 *  - bit 24     extended-key flag
 *  - bits 25-28 reserved (0)
 *  - bit 29     context code (0 for `WM_KEYDOWN` / `WM_KEYUP`)
 *  - bit 30     previous key state (0 for key-down, 1 for key-up)
 *  - bit 31     transition state (0 for key-down, 1 for key-up)
 *
 * The result is the unsigned 32-bit value in a non-negative [Long].
 */
object KeyMessageParams {
    private const val REPEAT_COUNT_ONE = 1L
    private const val SCAN_CODE_SHIFT = 16
    private const val EXTENDED_FLAG = 1L shl 24
    private const val KEY_UP_FLAGS = 0xC000_0000L // bits 30 and 31

    /** `lParam` for `WM_KEYDOWN`. [scanCode] must be a single byte (0..0xFF). */
    fun keyDownLParam(scanCode: Int, extended: Boolean = false): Long = base(scanCode, extended)

    /** `lParam` for `WM_KEYUP`. [scanCode] must be a single byte (0..0xFF). */
    fun keyUpLParam(scanCode: Int, extended: Boolean = false): Long =
        base(scanCode, extended) or KEY_UP_FLAGS

    private fun base(scanCode: Int, extended: Boolean): Long {
        require(scanCode in 0..0xFF) {
            "scanCode must be in 0..0xFF (pass the E0 prefix as extended = true): $scanCode"
        }
        val ext = if (extended) EXTENDED_FLAG else 0L
        return REPEAT_COUNT_ONE or (scanCode.toLong() shl SCAN_CODE_SHIFT) or ext
    }
}
