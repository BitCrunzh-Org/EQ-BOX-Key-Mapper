package core

/**
 * Delivery method the spike user picks by name for each send (spec 002, AC-1).
 * Each method is an explicit, separately evaluated choice; there is no silent
 * fallback from one method to another (technical design §4.4).
 */
enum class DeliveryMethod(val cliName: String) {
    /** Phase 0 method, unchanged: `PostMessage` key-down/key-up. */
    POST("post"),
    POST_ACTIVATE("post-activate"),
    POST_DIEMWIN("post-diemwin"),
    POST_CHAR("post-char"),
    FOCUS_HOP("focus-hop"),
    ;

    companion object {
        /**
         * The method whose [cliName] equals [input] after trimming surrounding
         * whitespace, ignoring case; null for anything else.
         */
        fun parse(input: String?): DeliveryMethod? {
            val name = input?.trim() ?: return null
            return entries.firstOrNull { it.cliName.equals(name, ignoreCase = true) }
        }
    }
}
