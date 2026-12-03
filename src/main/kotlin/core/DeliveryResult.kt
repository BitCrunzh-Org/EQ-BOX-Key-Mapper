package core

/**
 * Outcome of a background key send (technical design §6, AC-6).
 *
 * [API_CALL_SUCCEEDED] only means Windows accepted the API call; it does not
 * prove that the game processed the key.
 */
enum class DeliveryResult {
    API_CALL_SUCCEEDED,
    TARGET_NOT_FOUND,
    TARGET_NO_LONGER_VALID,
    UNSUPPORTED_INPUT_METHOD,
    ERROR,
}
