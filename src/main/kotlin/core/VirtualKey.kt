package core

/**
 * A Windows virtual-key code (AC-5). For the spike this is the only key
 * representation; it is not the Phase 1 mapping model.
 */
data class VirtualKey(val code: Int) {
    init {
        require(code in 0x01..0xFE) { "Virtual-key code must be in 0x01..0xFE: $code" }
    }
}
