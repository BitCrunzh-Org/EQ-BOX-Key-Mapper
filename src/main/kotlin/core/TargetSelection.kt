package core

/** Outcome of choosing a target from a numbered list (AC-3). */
sealed interface SelectionResult<out T> {
    data class Selected<out T>(val target: T) : SelectionResult<T>

    /** Input was rejected; [reason] explains why. Nothing was selected. */
    data class Rejected(val reason: String) : SelectionResult<Nothing>
}

/**
 * Parses the user's choice of target by 0-based list index (AC-3).
 *
 * Only a single non-negative decimal integer (surrounding whitespace allowed)
 * within the bounds of [candidates] is accepted; anything else is rejected.
 */
object TargetSelection {
    private val DECIMAL_INDEX = Regex("[0-9]+")

    fun <T> select(input: String?, candidates: List<T>): SelectionResult<T> {
        if (input == null) return SelectionResult.Rejected("No input")
        val text = input.trim()
        if (text.isEmpty()) return SelectionResult.Rejected("Empty input; enter a list index")
        if (candidates.isEmpty()) return SelectionResult.Rejected("No targets available")
        val lastIndex = candidates.size - 1
        if (!DECIMAL_INDEX.matches(text)) {
            return SelectionResult.Rejected("'$text' is not a list index; enter a number from 0 to $lastIndex")
        }
        val index = text.toIntOrNull()
        if (index == null || index > lastIndex) {
            return SelectionResult.Rejected("Index $text is out of range; enter a number from 0 to $lastIndex")
        }
        return SelectionResult.Selected(candidates[index])
    }
}
