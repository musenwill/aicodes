package io.github.musenwill.calc24

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.StringReader

class AnswerTableTest {

    // Android unit tests run with the module directory as working directory.
    private fun loadRealTable() = AnswerTable.load(File("src/main/assets/solutions.txt").reader())

    private fun load(text: String, expectedHands: Int = 3) =
        AnswerTable.load(StringReader(text), expectedHands)

    private fun assertRejected(text: String, expectedHands: Int = 3) {
        try {
            load(text, expectedHands)
            fail("expected InvalidAnswerTableException for:\n$text")
        } catch (e: InvalidAnswerTableException) {
            // expected
        }
    }

    // --- the real table bundled in the APK ---

    @Test
    fun realTableHasAllHands() {
        assertEquals(1820, loadRealTable().size)
    }

    @Test
    fun realTableSpotChecks() {
        val table = loadRealTable()
        assertEquals(listOf("24 = 8 / (3 - 8 / 3)"), table.solutions(listOf(3, 3, 8, 8)))
        assertEquals(emptyList<String>(), table.solutions(listOf(7, 7, 7, 7)))
        assertEquals(22, table.solutions(listOf(1, 1, 11, 13)).size)
    }

    @Test
    fun lookupIgnoresOrder() {
        val table = loadRealTable()
        assertEquals(table.solutions(listOf(1, 1, 11, 13)), table.solutions(listOf(13, 1, 11, 1)))
    }

    // --- block format: three parsing rules ---

    @Test
    fun parsesHeadersBlankLinesAndSolutions() {
        val table = load("# 3 3 8 8\n24 = 8 / (3 - 8 / 3)\n\n# 1 1 1 1\n\n# 2 2 2 3\n24 = a\n24 = b\n\n")
        assertEquals(3, table.size)
        assertEquals(listOf("24 = 8 / (3 - 8 / 3)"), table.solutions(listOf(3, 3, 8, 8)))
        assertEquals(emptyList<String>(), table.solutions(listOf(1, 1, 1, 1)))
        assertEquals(listOf("24 = a", "24 = b"), table.solutions(listOf(2, 2, 2, 3)))
    }

    // --- structural validation (the app must never start with a broken table) ---

    @Test
    fun rejectsWrongHandCount() {
        assertRejected("# 1 1 1 1\n\n", expectedHands = 1820)
    }

    @Test
    fun rejectsDuplicateHand() {
        assertRejected("# 1 1 1 1\n\n# 1 1 1 1\n\n", expectedHands = 2)
    }

    @Test
    fun rejectsNonAscendingHand() {
        assertRejected("# 2 1 1 1\n\n", expectedHands = 1)
    }

    @Test
    fun rejectsOutOfRangeHand() {
        assertRejected("# 0 1 1 1\n\n", expectedHands = 1)
        assertRejected("# 1 1 1 14\n\n", expectedHands = 1)
    }

    @Test
    fun rejectsHeaderWithoutFourNumbers() {
        assertRejected("# 1 1 1\n\n", expectedHands = 1)
        assertRejected("# 1 1 1 1 1\n\n", expectedHands = 1)
    }

    @Test
    fun rejectsSolutionWithoutPrefix() {
        assertRejected("# 1 1 1 1\n4 * 6\n\n", expectedHands = 1)
    }

    @Test
    fun rejectsSolutionBeforeAnyHeader() {
        assertRejected("24 = 1 * 2 * 3 * 4\n# 1 1 1 1\n\n", expectedHands = 1)
    }

    @Test
    fun rejectsNonNumericHeader() {
        assertRejected("# 1 1 1 x\n\n", expectedHands = 1)
    }
}
