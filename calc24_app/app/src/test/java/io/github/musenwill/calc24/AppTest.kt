package io.github.musenwill.calc24

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import io.github.musenwill.calc24.ui.Calc24App
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/**
 * Renders the real screen with a real ViewModel under Robolectric and drives
 * it like a user would. Screenshots of several device configurations are
 * written to build/reports/screenshots for visual review.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var vm: GameViewModel

    private fun table() = AnswerTable.load(File("src/main/assets/solutions.txt").reader())

    @Before
    fun setUp() {
        vm = GameViewModel(SavedStateHandle(), table(), Random(42))
    }

    private fun showScreen(fontScale: Float = 1f) {
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                Calc24App(vm)
            }
        }
        // The content composes on a later frame; interact only once it is there.
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("tile-0").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Clicks a node inside the sheet, scrolling it into view first (short windows scroll the sheet). */
    private fun clickInSheet(matcher: androidx.compose.ui.test.SemanticsNodeInteraction) {
        matcher.performScrollTo().performClick()
    }

    /**
     * Captures the whole screen: every window the WindowManager knows about
     * (main window, then the sheet's window with its scrim on top), the way
     * the device would compose them. Compose's captureToImage only ever copies
     * the Activity window under Robolectric, so it cannot show the sheet.
     */
    private fun captureTop(name: String) {
        compose.waitForIdle()
        val metrics = RuntimeEnvironment.getApplication().resources.displayMetrics
        val bitmap = Bitmap.createBitmap(metrics.widthPixels, metrics.heightPixels, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        windowRootViews().forEach { it.draw(canvas) }
        val dir = File("build/reports/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun windowRootViews(): List<android.view.View> {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val views = global.javaClass.getDeclaredField("mViews").apply { isAccessible = true }.get(global)
        @Suppress("UNCHECKED_CAST")
        return (views as List<android.view.View>).toList()
    }

    /** 我来出题 → digits → 出题. */
    private fun enter(vararg digits: Int) {
        compose.onNodeWithText("我来出题").performClick()
        compose.waitForIdle()
        digits.forEach { clickInSheet(compose.onNodeWithTag("key-$it")) }
        clickInSheet(compose.onNodeWithText("出题"))
        compose.waitForIdle()
    }

    private fun showAnswers() {
        compose.onNodeWithText("查看答案").performClick()
        compose.waitForIdle()
    }







    // --- main screen structure ---

    @Test
    fun coldStartShowsFourTilesThreeButtonsAndNoAnswers() {
        showScreen()
        (0..3).forEach { compose.onNodeWithTag("tile-$it").assertIsDisplayed() }
        compose.onNodeWithText("切换题目").assertIsDisplayed()
        compose.onNodeWithText("我来出题").assertIsDisplayed()
        compose.onNodeWithText("查看答案").assertIsDisplayed()
        compose.onNodeWithText("隐藏答案").assertDoesNotExist()
        compose.onNodeWithText("无解").assertDoesNotExist()
        compose.onAllNodesWithTag("answer-row").assertCountEquals(0)
        captureTop("01-cold-start")
    }

    @Test
    fun tilesShowTheHandInOrder() {
        showScreen()
        vm.ui.value.hand.forEachIndexed { i, n ->
            compose.onNodeWithTag("tile-$i").assertTextEquals("$n")
        }
    }

    @Test
    fun showAnswersListsAllSolutions() {
        showScreen()
        enter(1, 1, 11, 13)
        showAnswers()
        compose.onNodeWithText("共 22 种解法").assertIsDisplayed()
        compose.onAllNodesWithTag("answer-row").assertCountEquals(22)
        compose.onNodeWithText("24 = (1 * 11 + 13) / 1").assertIsDisplayed()
        captureTop("02-answers")
    }

    @Test
    fun showAnswersOnUnsolvableHandShowsTheBigNoSolution() {
        showScreen()
        enter(7, 7, 7, 7)
        showAnswers()
        compose.onNodeWithText("无解").assertIsDisplayed()
        compose.onAllNodesWithTag("answer-row").assertCountEquals(0)
        // 无解 counts as "showing answers": the button must offer to hide.
        compose.onNodeWithText("隐藏答案").assertIsDisplayed()
        captureTop("03-no-solution")

        compose.onNodeWithText("隐藏答案").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("无解").assertDoesNotExist()
        compose.onNodeWithText("查看答案").assertIsDisplayed()
    }

    @Test
    fun switchHandHidesAnswers() {
        showScreen()
        enter(3, 3, 8, 8)
        showAnswers()
        compose.onNodeWithText("共 1 种解法").assertIsDisplayed()
        compose.onNodeWithText("切换题目").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("共 1 种解法").assertDoesNotExist()
        compose.onAllNodesWithTag("answer-row").assertCountEquals(0)
        compose.onNodeWithText("查看答案").assertIsDisplayed()
        compose.onNodeWithText("隐藏答案").assertDoesNotExist()
    }

    // --- the answer button is a toggle (promote.md 6.5) ---

    @Test
    fun answerButtonTogglesBetweenShowAndHide() {
        showScreen()
        enter(3, 3, 8, 8)
        compose.onNodeWithText("查看答案").assertIsDisplayed()
        compose.onNodeWithText("隐藏答案").assertDoesNotExist()

        compose.onNodeWithText("查看答案").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("共 1 种解法").assertIsDisplayed()
        compose.onNodeWithText("隐藏答案").assertIsDisplayed()
        compose.onNodeWithText("查看答案").assertDoesNotExist()

        compose.onNodeWithText("隐藏答案").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("共 1 种解法").assertDoesNotExist()
        compose.onAllNodesWithTag("answer-row").assertCountEquals(0)
        compose.onNodeWithText("查看答案").assertIsDisplayed()
        compose.onNodeWithText("隐藏答案").assertDoesNotExist()
        // Hiding never touches the hand.
        compose.onNodeWithTag("tile-0").assertTextEquals("3")

        compose.onNodeWithText("查看答案").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("共 1 种解法").assertIsDisplayed()
        compose.onNodeWithText("隐藏答案").assertIsDisplayed()
    }

    @Test
    fun doubleTapOnTheAnswerButtonEndsUpHidden() {
        showScreen()
        enter(3, 3, 8, 8)
        compose.onNodeWithText("查看答案").performClick()
        compose.onNodeWithText("隐藏答案").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag("answer-row").assertCountEquals(0)
        compose.onNodeWithText("查看答案").assertIsDisplayed()
    }

    // --- sheet ---

    @Test
    fun openSheetThenExitRestoresThePreviousAnswers() {
        showScreen()
        enter(3, 3, 8, 8)
        showAnswers()
        compose.onNodeWithText("我来出题").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("出题").assertIsDisplayed()
        compose.onNodeWithText("出题").assertIsNotEnabled()
        clickInSheet(compose.onNodeWithTag("key-3"))
        captureTop("04-sheet")
        compose.onNodeWithContentDescription("退出").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("共 1 种解法").assertIsDisplayed()
        compose.onNodeWithText("隐藏答案").assertIsDisplayed()
        compose.onNodeWithText("出题").assertDoesNotExist()
    }

    @Test
    fun keypadFillsFourSlotsThenIgnoresFurtherDigits() {
        showScreen()
        compose.onNodeWithText("我来出题").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("出题").assertIsNotEnabled()
        listOf(3, 3, 8, 8, 5).forEach { clickInSheet(compose.onNodeWithTag("key-$it")) }
        compose.onNodeWithText("出题").assertIsEnabled()
        listOf("3", "3", "8", "8").forEachIndexed { i, d ->
            compose.onNodeWithTag("slot-$i").assertTextEquals(d)
        }
        captureTop("05-sheet-filled")

        clickInSheet(compose.onNodeWithTag("key-backspace"))
        compose.onNodeWithTag("slot-3").assertTextEquals("")
        compose.onNodeWithText("出题").assertIsNotEnabled()

        clickInSheet(compose.onNodeWithText("清空"))
        (0..3).forEach { compose.onNodeWithTag("slot-$it").assertTextEquals("") }
    }

    @Test
    fun submitReplacesTheHandInTypedOrderAndHidesAnswers() {
        showScreen()
        enter(8, 3, 3, 8)
        assertEquals(listOf(8, 3, 3, 8), vm.ui.value.hand)
        compose.onNodeWithTag("tile-0").assertTextEquals("8")
        compose.onNodeWithTag("tile-1").assertTextEquals("3")
        compose.onAllNodesWithTag("answer-row").assertCountEquals(0)
        compose.onNodeWithText("出题").assertDoesNotExist()
    }

    @Test
    fun backGestureOnTheSheetExitsIt() {
        showScreen()
        compose.onNodeWithText("我来出题").performClick()
        compose.waitForIdle()
        clickInSheet(compose.onNodeWithTag("key-3"))
        compose.onNodeWithContentDescription("退出").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("出题").assertDoesNotExist()
        assertEquals(emptyList<Int>(), vm.ui.value.sheetInput)
    }

    // --- screenshots for visual review at other device configurations ---

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun smallScreenWithLargeFontKeepsTilesAndButtonsOnOneLine() {
        showScreen(fontScale = 1.3f)
        (0..3).forEach { compose.onNodeWithTag("tile-$it").assertIsDisplayed() }
        compose.onNodeWithText("切换题目").assertIsDisplayed()
        compose.onNodeWithText("我来出题").assertIsDisplayed()
        compose.onNodeWithText("查看答案").assertIsDisplayed()
        showAnswers()
        captureTop("06-small-large-font")
        compose.onNodeWithText("我来出题").performClick()
        listOf(3, 3, 8, 8).forEach { clickInSheet(compose.onNodeWithTag("key-$it")) }
        compose.onNodeWithText("出题").assertIsEnabled()
        captureTop("07-small-sheet")
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-mdpi")
    fun smallestSupportedScreenStillFitsEverything() {
        showScreen(fontScale = 2.0f)
        (0..3).forEach { compose.onNodeWithTag("tile-$it").assertIsDisplayed() }
        compose.onNodeWithText("切换题目").assertIsDisplayed()
        compose.onNodeWithText("查看答案").assertIsDisplayed()
        captureTop("08-smallest-largest-font")
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-night-xxhdpi")
    fun darkMode() {
        showScreen()
        enter(1, 1, 11, 13)
        showAnswers()
        captureTop("09-dark")
    }

    @Test
    @Config(qualifiers = "w412dp-h460dp-xxhdpi")
    fun shortWindowKeepsHandAndButtonsVisibleAndSheetScrollable() {
        showScreen()
        enter(3, 3, 8, 8)
        showAnswers()
        compose.onNodeWithText("共 1 种解法").assertIsDisplayed()
        compose.onNodeWithText("切换题目").assertIsDisplayed()
        captureTop("10-short-answers")
        compose.onNodeWithText("我来出题").performClick()
        compose.waitForIdle()
        listOf(1, 1, 11, 13).forEach { clickInSheet(compose.onNodeWithTag("key-$it")) }
        clickInSheet(compose.onNodeWithText("出题").also { compose.onNodeWithText("出题").assertIsEnabled() })
        compose.waitForIdle()
        compose.onNodeWithText("出题").assertDoesNotExist()
        compose.onNodeWithText("共 22 种解法").assertDoesNotExist()
    }
}
