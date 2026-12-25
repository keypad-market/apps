package io.github.djmcc34.solitare

import kotlin.random.Random

// Pile ids: the four foundations are 2..5 (one per suit), the seven columns are 6..12.
const val STOCK = 0
const val WASTE = 1
const val FOUNDATION = 2
const val TABLEAU = 6

const val KING = 12

// A card is an Int 0..51 = suit * 13 + rank. Rank 0 is the ace. Suits: spade, heart, club, diamond.
fun rank(card: Int) = card % 13
fun suit(card: Int) = card / 13
fun isRed(card: Int) = suit(card) % 2 == 1

/** The first [down] of [cards] are face down; the last card is the uncovered one. */
data class Column(val down: Int, val cards: List<Int>) {
    val up get() = cards.size - down
}

/** One immutable position. Moves return the next position, or null if they are illegal. */
data class Board(
    val stock: List<Int>,
    val waste: List<Int>,
    val foundation: List<Int>, // number of cards on each suit's pile
    val columns: List<Column>,
) {
    val isWon get() = foundation.sum() == 52

    fun draw(): Board? = when {
        stock.isNotEmpty() -> copy(stock = stock.dropLast(1), waste = waste + stock.last())
        waste.isNotEmpty() -> copy(stock = waste.reversed(), waste = emptyList())
        else -> null
    }

    /** The cards picked up by taking [count] from [pile]; empty if that isn't allowed. */
    fun take(pile: Int, count: Int): List<Int> = when {
        pile >= TABLEAU -> columns[pile - TABLEAU].let {
            if (count in 1..it.up) it.cards.takeLast(count) else emptyList()
        }
        count != 1 || pile == STOCK -> emptyList()
        pile == WASTE -> waste.takeLast(1)
        else -> (pile - FOUNDATION).let { s ->
            if (foundation[s] > 0) listOf(s * 13 + foundation[s] - 1) else emptyList()
        }
    }

    /** Moving to any foundation puts the card on its own suit's pile. */
    fun move(from: Int, count: Int, to: Int): Board? {
        val cards = take(from, count)
        if (cards.isEmpty() || from == to) return null
        val first = cards[0]
        return when {
            to >= TABLEAU -> {
                val target = columns[to - TABLEAU]
                val top = target.cards.lastOrNull()
                val fits = if (top == null) rank(first) == KING
                else isRed(top) != isRed(first) && rank(top) == rank(first) + 1
                if (!fits) return null
                without(from, count).withColumn(to, target.copy(cards = target.cards + cards))
            }
            to >= FOUNDATION -> {
                val fromFoundation = from in FOUNDATION until TABLEAU
                if (count != 1 || fromFoundation || foundation[suit(first)] != rank(first)) return null
                without(from, 1).withFoundation(suit(first), +1)
            }
            else -> null
        }
    }

    private fun without(pile: Int, count: Int): Board = when {
        pile >= TABLEAU -> {
            val column = columns[pile - TABLEAU]
            val left = column.cards.dropLast(count)
            // Uncovering a face-down card turns it over.
            withColumn(pile, Column(minOf(column.down, maxOf(left.size - 1, 0)), left))
        }
        pile == WASTE -> copy(waste = waste.dropLast(1))
        else -> withFoundation(pile - FOUNDATION, -1)
    }

    private fun withColumn(pile: Int, column: Column) =
        copy(columns = columns.mapIndexed { i, c -> if (i == pile - TABLEAU) column else c })

    private fun withFoundation(suit: Int, change: Int) =
        copy(foundation = foundation.mapIndexed { i, n -> if (i == suit) n + change else n })

    fun encode(): String =
        (listOf(stock, waste, foundation) + columns.map { listOf(it.down) + it.cards })
            .joinToString("|") { it.joinToString(",") }

    companion object {
        fun deal(random: Random = Random): Board {
            val deck = (0 until 52).shuffled(random)
            var next = 0
            val columns = List(7) { i -> Column(i, deck.subList(next, next + i + 1)).also { next += i + 1 } }
            return Board(deck.drop(next), emptyList(), listOf(0, 0, 0, 0), columns)
        }

        /** Throws IllegalArgumentException if [text] isn't a complete, valid position. */
        fun decode(text: String): Board {
            val piles = text.split("|").map { p -> if (p.isEmpty()) emptyList() else p.split(",").map { it.toInt() } }
            require(piles.size == 10 && piles.drop(3).all { it.isNotEmpty() })
            val board = Board(piles[0], piles[1], piles[2], piles.drop(3).map { Column(it[0], it.drop(1)) })
            require(board.foundation.size == 4 && board.foundation.all { it in 0..13 })
            require(board.columns.all { it.down in 0..maxOf(it.cards.size - 1, 0) })
            val all = board.stock + board.waste + board.columns.flatMap { it.cards } +
                board.foundation.flatMapIndexed { s, n -> List(n) { s * 13 + it } }
            require(all.sorted() == (0 until 52).toList())
            return board
        }
    }
}

/** The current position plus everything needed to undo back to the deal. */
class Game private constructor(private val boards: MutableList<Board>) {
    constructor(start: Board = Board.deal()) : this(mutableListOf(start))

    val board get() = boards.last()

    /** Makes [next] current; false if it is null, i.e. the move was illegal. */
    fun play(next: Board?): Boolean = next != null && boards.add(next)

    fun undo(): Boolean {
        if (boards.size == 1) return false
        boards.removeAt(boards.lastIndex)
        return true
    }

    fun save(): String = boards.joinToString("\n") { it.encode() }

    companion object {
        /** Null if there is no save or it is damaged. */
        fun load(text: String?): Game? = try {
            text?.let { Game(it.split("\n").map(Board::decode).toMutableList()) }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
