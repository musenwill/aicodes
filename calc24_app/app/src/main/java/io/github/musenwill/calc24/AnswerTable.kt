package io.github.musenwill.calc24

import java.io.Reader

/** Thrown when the bundled answer table is malformed or incomplete (promote.md 3.3). */
class InvalidAnswerTableException(message: String) : Exception(message)

/**
 * The complete 1-13 answer table bundled as an asset (promote.md section 3).
 * Lookup is by hand, regardless of the order in which the numbers are given.
 */
class AnswerTable private constructor(private val table: Map<Int, List<String>>) {

    /** Number of distinct hands in the table. */
    val size: Int get() = table.size

    /**
     * Solutions for [hand] in the table's order; empty when the hand has no
     * solution. The hand is expected to hold four numbers in 1..13.
     */
    fun solutions(hand: List<Int>): List<String> = table[key(hand.sorted())] ?: emptyList()

    companion object {
        /** All hands with 1 <= a <= b <= c <= d <= 13: C(16, 4). */
        const val HAND_COUNT = 1820

        private const val HEADER_PREFIX = "# "
        private const val SOLUTION_PREFIX = "24 = "

        /**
         * Parses the block format (three rules: a line starting with "# "
         * begins a hand, blank lines are skipped, every other line is a
         * solution of the current hand) and validates the structure.
         * [expectedHands] exists so tests can load small tables.
         */
        fun load(reader: Reader, expectedHands: Int = HAND_COUNT): AnswerTable {
            val table = HashMap<Int, MutableList<String>>()
            var current: Int? = null
            reader.useLines { lines ->
                lines.forEachIndexed { index, line ->
                    when {
                        line.isEmpty() -> Unit
                        line.startsWith(HEADER_PREFIX) -> {
                            val hand = parseHand(line, index)
                            if (table.putIfAbsent(hand, ArrayList()) != null) {
                                throw invalid(index, "duplicate hand ${line.removePrefix(HEADER_PREFIX)}")
                            }
                            current = hand
                        }
                        !line.startsWith(SOLUTION_PREFIX) ->
                            throw invalid(index, "solution lacks the \"$SOLUTION_PREFIX\" prefix: $line")
                        else -> {
                            val hand = current ?: throw invalid(index, "solution before any hand header")
                            table.getValue(hand).add(line)
                        }
                    }
                }
            }
            if (table.size != expectedHands) {
                throw InvalidAnswerTableException("expected $expectedHands hands, found ${table.size}")
            }
            return AnswerTable(table)
        }

        private fun parseHand(header: String, index: Int): Int {
            val parts = header.removePrefix(HEADER_PREFIX).split(' ')
            if (parts.size != 4) throw invalid(index, "hand header must list 4 numbers: $header")
            val numbers = parts.map { it.toIntOrNull() ?: throw invalid(index, "non-numeric hand header: $header") }
            if (numbers.any { it !in 1..13 }) throw invalid(index, "hand numbers must be in 1..13: $header")
            if (numbers.zipWithNext().any { (a, b) -> a > b }) {
                throw invalid(index, "hand numbers must be ascending: $header")
            }
            return key(numbers)
        }

        /** Packs an ascending hand into one int, four bits per number. */
        private fun key(sorted: List<Int>): Int = sorted.fold(0) { acc, n -> (acc shl 4) or n }

        private fun invalid(index: Int, message: String) =
            InvalidAnswerTableException("line ${index + 1}: $message")
    }
}
