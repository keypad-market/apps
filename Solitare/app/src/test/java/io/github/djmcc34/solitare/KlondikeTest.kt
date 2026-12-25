package io.github.djmcc34.solitare

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class KlondikeTest {
    private val spade = 0
    private val heart = 13
    private val club = 26
    private val diamond = 39
    // Ranks are zero-based: ace 0 ... queen 11, king 12.

    private fun board(
        vararg columns: Column,
        stock: List<Int> = emptyList(),
        waste: List<Int> = emptyList(),
        foundation: List<Int> = listOf(0, 0, 0, 0),
    ) = Board(stock, waste, foundation, columns.toList() + List(7 - columns.size) { Column(0, emptyList()) })

    private fun up(vararg cards: Int) = Column(0, cards.toList())

    @Test fun dealIsStandard() {
        val b = Board.deal(Random(1))
        assertEquals(24, b.stock.size)
        assertEquals((1..7).toList(), b.columns.map { it.cards.size })
        assertTrue(b.columns.all { it.up == 1 })
        assertEquals(b, Board.decode(b.encode())) // decode also checks all 52 cards are there
    }

    @Test fun drawTakesOneThenRecyclesInOrder() {
        var b = board(stock = listOf(1, 2, 3))
        b = b.draw()!!
        assertEquals(listOf(3), b.waste)
        b = b.draw()!!.draw()!!.draw()!!
        assertEquals(listOf(1, 2, 3), b.stock)
        assertTrue(b.waste.isEmpty())
        assertNull(board().draw())
    }

    @Test fun columnsBuildDownInAlternatingColours() {
        fun legal(card: Int, onto: Int) = board(up(card), up(onto)).move(TABLEAU, 1, TABLEAU + 1) != null
        assertTrue(legal(heart + 5, spade + 6))
        assertTrue(legal(club + 5, diamond + 6))
        assertFalse(legal(club + 5, spade + 6)) // same colour
        assertFalse(legal(heart + 6, spade + 5)) // wrong way
        assertFalse(legal(heart + 4, spade + 6)) // skips a rank
        assertFalse(legal(heart + 12, spade + 0)) // king on ace
    }

    @Test fun onlyKingsGoToEmptyColumns() {
        assertNotNull(board(up(heart + 12)).move(TABLEAU, 1, TABLEAU + 1))
        assertNull(board(up(heart + 11)).move(TABLEAU, 1, TABLEAU + 1))
    }

    @Test fun takesTheChosenNumberAndTurnsOverTheNextCard() {
        val b = board(Column(1, listOf(club, spade + 6, heart + 5, spade + 4)), up(diamond + 6), up(diamond + 7))
        val two = b.move(TABLEAU, 2, TABLEAU + 1)
        assertNull(two) // red 6 on red 7
        val three = b.move(TABLEAU, 3, TABLEAU + 2)!!
        assertEquals(listOf(diamond + 7, spade + 6, heart + 5, spade + 4), three.columns[2].cards)
        assertEquals(Column(0, listOf(club)), three.columns[0])
        assertTrue(b.take(TABLEAU, 4).isEmpty()) // face down
        assertTrue(b.take(TABLEAU, 0).isEmpty())
    }

    @Test fun foundationsBuildUpBySuit() {
        val b = board(up(spade + 1), up(heart + 1), waste = listOf(spade))
        assertNull(b.move(TABLEAU, 1, FOUNDATION))
        val ace = b.move(WASTE, 1, FOUNDATION)!!
        assertEquals(listOf(1, 0, 0, 0), ace.foundation)
        assertNull(ace.move(TABLEAU + 1, 1, FOUNDATION))
        assertEquals(2, ace.move(TABLEAU, 1, FOUNDATION)!!.foundation[0])
    }

    @Test fun foundationCardCanComeBack() {
        val b = board(up(heart + 2), foundation = listOf(2, 0, 0, 0))
        val back = b.move(FOUNDATION, 1, TABLEAU)!!
        assertEquals(listOf(heart + 2, spade + 1), back.columns[0].cards)
        assertEquals(1, back.foundation[0])
        assertNull(b.move(FOUNDATION, 1, FOUNDATION + 1))
    }

    @Test fun nothingMovesOntoStockOrWaste() {
        val b = board(up(spade), stock = listOf(5))
        assertNull(b.move(TABLEAU, 1, STOCK))
        assertNull(b.move(TABLEAU, 1, WASTE))
        assertNull(b.move(STOCK, 1, TABLEAU))
    }

    @Test fun lastCardWins() {
        val b = board(up(diamond + 12), foundation = listOf(13, 13, 13, 12))
        assertFalse(b.isWon)
        assertTrue(b.move(TABLEAU, 1, FOUNDATION)!!.isWon)
    }

    @Test fun undoAndSaveKeepHistory() {
        val start = Board.deal(Random(2))
        val game = Game(start)
        assertFalse(game.undo())
        assertFalse(game.play(null))
        game.play(game.board.draw())
        val loaded = Game.load(game.save())!!
        assertEquals(game.board, loaded.board)
        assertTrue(loaded.undo())
        assertEquals(start, loaded.board)
    }

    @Test fun damagedSavesAreRejected() {
        val good = Game(Board.deal(Random(3))).save()
        assertNull(Game.load(null))
        assertNull(Game.load(""))
        assertNull(Game.load(good.dropLast(4)))
        assertNull(Game.load(good.replaceFirst(",", ",x")))
    }

    @Test fun randomPlayNeverLosesACard() {
        val random = Random(4)
        var b = Board.deal(random)
        repeat(20_000) {
            val next = if (random.nextInt(5) == 0) b.draw()
            else b.move(random.nextInt(13), 1 + random.nextInt(4), random.nextInt(13))
            if (next != null) {
                b = next
                assertEquals(b, Board.decode(b.encode()))
                assertTrue(b.columns.all { it.cards.isEmpty() || it.up > 0 })
            }
        }
    }

    @Test fun cascadeBouncesLowerEachTimeAndLeaves() {
        val f = Flight(200f, 0f, -1.2f, 0.4f, 276f)
        val peaks = mutableListOf<Float>()
        var peak = 276f
        var steps = 0
        while (f.x > -33f) {
            f.step()
            assertTrue(f.y <= 276f)
            if (f.y == 276f) { peaks += peak; peak = 276f } else peak = minOf(peak, f.y)
            assertTrue(++steps < 1000)
        }
        assertTrue(peaks.size >= 3)
        assertEquals(peaks.sorted(), peaks) // y grows downwards, so each peak is lower
    }
}
