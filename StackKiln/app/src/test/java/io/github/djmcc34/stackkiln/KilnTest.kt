package io.github.djmcc34.stackkiln

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KilnTest {
    /** Fills the bottom of the well from rows of digits, top row first; dots are empty. */
    private fun kiln(vararg rows: String) = Kiln(Random(1)).apply {
        for ((i, line) in rows.withIndex()) for ((c, block) in line.withIndex()) {
            grid[(ROWS - rows.size + i) * COLUMNS + c] = if (block == '.') EMPTY else block.digitToInt()
        }
        piece = Piece(1, intArrayOf(1, 2))
    }

    private fun Kiln.rows(count: Int) = List(count) { i ->
        (0 until COLUMNS).joinToString("") { c ->
            grid[(ROWS - count + i) * COLUMNS + c].let { if (it == EMPTY) "." else "$it" }
        }
    }

    private fun Kiln.finishFiring() {
        repeat(1000) { if (phase == Phase.FIRING || phase == Phase.SETTLING) step(1f / 60, false) }
    }

    @Test
    fun fourJoinedBlocksMatchButThreeOrDiagonalOnesDoNot() {
        assertEquals(4, kiln("1......", "111....").findMatches())
        assertEquals(0, kiln("111.1..").findMatches())
        assertEquals(0, kiln("1.1....", ".1.1...").findMatches())
        assertEquals(9, kiln("22222..", "1111...").findMatches())
    }

    @Test
    fun rowsDoNotJoinAroundTheEdge() {
        assertEquals(0, kiln("1......", ".....11", "1......").findMatches())
        assertEquals(0, kiln(".....11", "11.....").findMatches())
    }

    @Test
    fun blocksSettleIntoGaps() {
        val game = kiln("3.2....", "...1...", "1......")
        game.settle()
        assertEquals(listOf("3......", "1.21..."), game.rows(2))
    }

    @Test
    fun firedBlocksClearAndTheRestFall() {
        val game = kiln("222....", "111....")
        game.piece = Piece(1, intArrayOf(1, 3))
        game.drop()
        val dropped = game.score
        game.finishFiring()
        assertEquals(1, game.chain)
        assertEquals(40, game.score - dropped)
        assertEquals(listOf("2223..."), game.rows(1))
    }

    @Test
    fun chainLinksDouble() {
        // The 1 completes the row of 1s; the 2s above it then fall onto the lone 2.
        val game = kiln("222....", "111....", "2333...")
        game.piece = Piece(1, intArrayOf(1, 4))
        game.drop()
        val dropped = game.score
        game.finishFiring()
        assertEquals(40 + 80, game.score - dropped)
        assertEquals(2, game.bestChain)
        assertEquals(listOf("...4...", ".333..."), game.rows(2))
    }

    @Test
    fun kilnBlockClearsTheGlazeItLandsOn() {
        val game = kiln("1.2.1..", "2121...")
        game.piece = Piece(0, intArrayOf(KILN))
        game.column = 0
        game.drop()
        game.finishFiring()
        assertEquals(listOf("..2....", "2.2...."), game.rows(2))
        val bare = kiln("1......")
        bare.piece = Piece(0, intArrayOf(KILN))
        bare.column = 3
        bare.drop()
        bare.finishFiring()
        assertEquals(listOf("1......"), bare.rows(1))
    }

    @Test
    fun piecesRotateOffTheWalls() {
        val game = kiln()
        game.piece = Piece(1, intArrayOf(1, 2))
        repeat(9) { game.move(1) }
        assertEquals(COLUMNS - 1, game.blockColumn(0))
        repeat(4) {
            game.rotate()
            for (i in 0 until 2) assertTrue(game.blockColumn(i) in 0 until COLUMNS)
        }
        assertEquals(0, game.turns)
    }

    @Test
    fun holdingSwapsOncePerPiece() {
        val game = kiln()
        val first = game.piece
        val second = game.next
        game.swap()
        assertEquals(second, game.piece)
        game.swap()
        assertEquals(second, game.piece)
        assertEquals(first, game.held)
    }

    @Test
    fun aFullWellEndsTheGameAndSpeedRises() {
        val game = kiln()
        val slow = game.fallSeconds
        game.score = 4000
        assertTrue(game.fallSeconds < slow / 2)
        repeat(200) {
            game.drop()
            game.finishFiring()
        }
        assertEquals(Phase.OVER, game.phase)
    }

    @Test
    fun savedGamesComeBackTheSame() {
        val game = kiln("12341..", "4321...")
        game.swap()
        game.rotate()
        assertEquals(game.save(), Kiln.load(game.save())!!.save())
        // Saved mid-fire, the match still goes off after loading.
        val firing = kiln("111....")
        firing.piece = Piece(1, intArrayOf(1, 3))
        firing.drop()
        repeat(15) { firing.step(1f / 60, false) }
        assertEquals(Phase.FIRING, firing.phase)
        val copy = Kiln.load(firing.save())!!
        copy.finishFiring()
        assertEquals(listOf("...3..."), copy.rows(1))
        assertNull(Kiln.load(""))
        assertNull(Kiln.load(game.save().replaceFirst("1", "9")))
    }
}
