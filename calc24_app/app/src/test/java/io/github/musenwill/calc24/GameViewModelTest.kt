package io.github.musenwill.calc24

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class GameViewModelTest {

    private val table = AnswerTable.load(File("src/main/assets/solutions.txt").reader())

    private fun vm(seed: Int = 1, saved: SavedStateHandle = SavedStateHandle()) =
        GameViewModel(saved, table, Random(seed))

    // Row numbers refer to the state transition table in promote.md, section 7.

    // 1: cold start without saved state
    @Test
    fun coldStartShowsRandomHandWithoutAnswers() {
        val s = vm().ui.value
        assertEquals(4, s.hand.size)
        assertTrue(s.hand.all { it in 1..13 })
        assertFalse(s.answerVisible)
        assertFalse(s.sheetOpen)
        assertTrue(s.sheetInput.isEmpty())
    }

    // 3: switch hand
    @Test
    fun switchHandChangesHandAndHidesAnswers() {
        val vm = vm()
        vm.showAnswers()
        val before = vm.ui.value.hand
        vm.switchHand()
        val s = vm.ui.value
        assertNotEquals(before.sorted(), s.hand.sorted())
        assertFalse(s.answerVisible)
        assertTrue(s.hand.all { it in 1..13 })
    }

    @Test
    fun switchHandNeverRepeatsThePreviousHand() {
        val vm = vm()
        repeat(10_000) {
            val before = vm.ui.value.hand.sorted()
            vm.switchHand()
            val after = vm.ui.value.hand
            assertTrue(after.all { it in 1..13 })
            assertNotEquals("same hand twice in a row at iteration $it", before, after.sorted())
        }
    }

    @Test
    fun randomHandsCoverTheWholeRange() {
        val vm = vm(seed = 7)
        val seen = mutableSetOf<Int>()
        repeat(10_000) {
            vm.switchHand()
            seen += vm.ui.value.hand
        }
        assertEquals((1..13).toSet(), seen)
    }

    // 10 and 11: show and hide answers
    @Test
    fun showAnswersRevealsAndIsIdempotent() {
        val vm = vm()
        vm.showAnswers()
        val shown = vm.ui.value
        assertTrue(shown.answerVisible)
        vm.showAnswers()
        assertEquals(shown, vm.ui.value)
    }

    @Test
    fun hideAnswersBlanksTheAreaAndKeepsTheHand() {
        val vm = vm()
        val hand = vm.ui.value.hand
        vm.showAnswers()
        vm.hideAnswers()
        assertFalse(vm.ui.value.answerVisible)
        assertEquals(hand, vm.ui.value.hand)
    }

    @Test
    fun hideAnswersOnHiddenStateIsNoOp() {
        val vm = vm()
        val before = vm.ui.value
        vm.hideAnswers()
        assertEquals(before, vm.ui.value)
    }

    @Test
    fun answersCanBeShownAgainAfterHiding() {
        val vm = vm()
        repeat(3) {
            vm.showAnswers()
            assertTrue(vm.ui.value.answerVisible)
            vm.hideAnswers()
            assertFalse(vm.ui.value.answerVisible)
        }
    }

    @Test
    fun hiddenStateSurvivesProcessDeath() {
        val saved = SavedStateHandle()
        vm(seed = 1, saved = saved).apply {
            showAnswers()
            hideAnswers()
        }
        assertFalse(vm(seed = 2, saved = saved).ui.value.answerVisible)
    }

    @Test
    fun answersFollowTheHand() {
        val vm = vm()
        vm.openSheet()
        listOf(3, 3, 8, 8).forEach(vm::pressDigit)
        vm.submitSheet()
        assertEquals(listOf("24 = 8 / (3 - 8 / 3)"), vm.answers())
        assertEquals(listOf(3, 3, 8, 8), vm.ui.value.hand)
    }

    // 4: open sheet
    @Test
    fun openSheetStartsEmptyAndKeepsMainState() {
        val vm = vm()
        vm.showAnswers()
        val before = vm.ui.value
        vm.openSheet()
        val s = vm.ui.value
        assertTrue(s.sheetOpen)
        assertTrue(s.sheetInput.isEmpty())
        assertEquals(before.hand, s.hand)
        assertTrue(s.answerVisible)
    }

    // 5 and 6: digit keys
    @Test
    fun digitKeysFillUpToFourAndThenIgnore() {
        val vm = vm()
        vm.openSheet()
        listOf(3, 3, 8, 8, 5).forEach(vm::pressDigit)
        assertEquals(listOf(3, 3, 8, 8), vm.ui.value.sheetInput)
    }

    // 7: backspace and clear
    @Test
    fun backspaceRemovesTheLastDigitAndIgnoresEmptyInput() {
        val vm = vm()
        vm.openSheet()
        vm.backspace()
        assertTrue(vm.ui.value.sheetInput.isEmpty())
        vm.pressDigit(3)
        vm.pressDigit(5)
        vm.backspace()
        assertEquals(listOf(3), vm.ui.value.sheetInput)
    }

    @Test
    fun clearEmptiesTheInputAndIgnoresEmptyInput() {
        val vm = vm()
        vm.openSheet()
        vm.clearInput()
        assertTrue(vm.ui.value.sheetInput.isEmpty())
        vm.pressDigit(3)
        vm.pressDigit(5)
        vm.clearInput()
        assertTrue(vm.ui.value.sheetInput.isEmpty())
    }

    // 8: submit
    @Test
    fun submitReplacesHandInTypedOrderAndHidesAnswers() {
        val vm = vm()
        vm.showAnswers()
        vm.openSheet()
        listOf(8, 3, 3, 8).forEach(vm::pressDigit)
        vm.submitSheet()
        val s = vm.ui.value
        assertEquals(listOf(8, 3, 3, 8), s.hand)
        assertFalse(s.sheetOpen)
        assertTrue(s.sheetInput.isEmpty())
        assertFalse(s.answerVisible)
    }

    @Test
    fun submitRequiresFourDigits() {
        val vm = vm()
        val before = vm.ui.value.hand
        vm.openSheet()
        listOf(1, 2, 3).forEach(vm::pressDigit)
        vm.submitSheet()
        val s = vm.ui.value
        assertTrue(s.sheetOpen)
        assertEquals(listOf(1, 2, 3), s.sheetInput)
        assertEquals(before, s.hand)
    }

    // 9: exit
    @Test
    fun closeSheetRestoresThePreviousState() {
        val vm = vm()
        vm.showAnswers()
        val before = vm.ui.value
        vm.openSheet()
        vm.pressDigit(3)
        vm.closeSheet()
        val s = vm.ui.value
        assertFalse(s.sheetOpen)
        assertTrue(s.sheetInput.isEmpty())
        assertEquals(before.hand, s.hand)
        assertTrue(s.answerVisible)
    }

    @Test
    fun submitAllowsTheSameHandAsBefore() {
        val vm = vm()
        val hand = vm.ui.value.hand
        vm.showAnswers()
        vm.openSheet()
        hand.forEach(vm::pressDigit)
        vm.submitSheet()
        val s = vm.ui.value
        assertEquals(hand, s.hand)
        assertFalse(s.answerVisible)
    }

    // 2: cold start with saved state (process death)
    @Test
    fun restoresHandAndAnswerVisibilityAfterProcessDeath() {
        val saved = SavedStateHandle()
        vm(seed = 1, saved = saved).apply { showAnswers() }
        val restored = vm(seed = 2, saved = saved).ui.value
        assertEquals(vm(seed = 1).ui.value.hand, restored.hand)
        assertTrue(restored.answerVisible)
        assertFalse(restored.sheetOpen)
        assertTrue(restored.sheetInput.isEmpty())
    }

    @Test
    fun restoreClosesTheSheetAndDiscardsInput() {
        val saved = SavedStateHandle()
        vm(seed = 1, saved = saved).apply {
            openSheet()
            pressDigit(3)
        }
        val restored = vm(seed = 2, saved = saved).ui.value
        assertFalse(restored.sheetOpen)
        assertTrue(restored.sheetInput.isEmpty())
    }

    @Test
    fun handSurvivesManyRestores() {
        val saved = SavedStateHandle()
        val vm = vm(seed = 3, saved = saved)
        vm.switchHand()
        vm.switchHand()
        val restored = vm(seed = 9, saved = saved)
        assertEquals(vm.ui.value.hand, restored.ui.value.hand)
        assertTrue(restored.ui.value.hand.all { it in 1..13 })
    }
}
