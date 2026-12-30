package io.github.musenwill.calc24

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

/** The state variables of promote.md section 4.1. */
data class UiState(
    val hand: List<Int>,
    val answerVisible: Boolean = false,
    val sheetOpen: Boolean = false,
    val sheetInput: List<Int> = emptyList(),
)

/**
 * Holds the whole UI state and implements the transitions of promote.md
 * section 7. Every update is synchronous; `hand` and `answerVisible` survive
 * process death through [SavedStateHandle] (section 4.4).
 */
class GameViewModel(
    private val savedState: SavedStateHandle,
    private val table: AnswerTable,
    private val random: Random = Random.Default,
) : ViewModel() {

    private val _ui = MutableStateFlow(initialState())

    /** Current state. */
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private fun initialState(): UiState {
        val savedHand = savedState.get<ArrayList<Int>>(KEY_HAND)
        return if (savedHand != null && savedHand.size == 4 && savedHand.all { it in 1..13 }) {
            UiState(hand = savedHand, answerVisible = savedState[KEY_ANSWER_VISIBLE] ?: false)
        } else {
            UiState(hand = randomHand(excluding = null))
        }
    }

    /** Solutions of the current hand; empty when it has none. */
    fun answers(): List<String> = table.solutions(_ui.value.hand)

    // Transitions are numbered as in promote.md section 7.

    /** 3: a new random hand whose sorted numbers differ from the current one; answers hidden. */
    fun switchHand() = setState { UiState(hand = randomHand(excluding = it.hand.sorted())) }

    /** 4: opens the sheet with empty input; the main screen state is untouched. */
    fun openSheet() = setState { it.copy(sheetOpen = true, sheetInput = emptyList()) }

    /** 5/6: appends a digit while fewer than four were entered; ignored afterwards. */
    fun pressDigit(digit: Int) = setState {
        if (it.sheetOpen && it.sheetInput.size < HAND_SIZE) it.copy(sheetInput = it.sheetInput + digit) else it
    }

    /** 7: removes the last digit; nothing to do on empty input. */
    fun backspace() = setState {
        if (it.sheetOpen && it.sheetInput.isNotEmpty()) it.copy(sheetInput = it.sheetInput.dropLast(1)) else it
    }

    /** 7: drops every digit. */
    fun clearInput() = setState { if (it.sheetOpen) it.copy(sheetInput = emptyList()) else it }

    /** 8: the typed numbers become the hand, in typed order; answers hidden; sheet closed. */
    fun submitSheet() = setState {
        if (it.sheetOpen && it.sheetInput.size == HAND_SIZE) UiState(hand = it.sheetInput) else it
    }

    /** 9: exits the sheet; the main screen returns to its previous state. */
    fun closeSheet() = setState { if (it.sheetOpen) it.copy(sheetOpen = false, sheetInput = emptyList()) else it }

    /** 10: reveals the answers of the current hand; a no-op when they are already visible. */
    fun showAnswers() = setState { it.copy(answerVisible = true) }

    /** 11: hides the answers again; the hand is untouched and a hidden state stays as it is. */
    fun hideAnswers() = setState { it.copy(answerVisible = false) }

    private fun setState(transform: (UiState) -> UiState) {
        val next = transform(_ui.value)
        _ui.value = next
        savedState[KEY_HAND] = ArrayList(next.hand)
        savedState[KEY_ANSWER_VISIBLE] = next.answerVisible
    }

    /** Four independent uniform draws from 1..13, redrawn until it differs from [excluding] (a sorted hand). */
    private fun randomHand(excluding: List<Int>?): List<Int> {
        while (true) {
            val hand = List(HAND_SIZE) { random.nextInt(1, 14) }
            if (excluding == null || hand.sorted() != excluding) return hand
        }
    }

    private companion object {
        const val HAND_SIZE = 4
        const val KEY_HAND = "hand"
        const val KEY_ANSWER_VISIBLE = "answerVisible"
    }
}
