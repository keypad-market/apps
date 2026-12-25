package io.github.djmcc34.chess

import kotlin.math.abs
import kotlin.random.Random

const val PAWN = 1
const val KNIGHT = 2
const val BISHOP = 3
const val ROOK = 4
const val QUEEN = 5
const val KING = 6

const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

/** More than the 218 moves any legal position can have. */
const val MAX_MOVES = 256

// A move packs from (6 bits), to (6 bits) and the promotion piece (0 if none).
fun moveOf(from: Int, to: Int, promotion: Int = 0) = from or (to shl 6) or (promotion shl 12)
fun fromOf(move: Int) = move and 63
fun toOf(move: Int) = move shr 6 and 63
fun promotionOf(move: Int) = move shr 12

private fun walk(square: Int, rowStep: Int, colStep: Int, limit: Int): List<Int> {
    val row = square / 8
    val col = square % 8
    return (1..limit).map { row + it * rowStep to col + it * colStep }
        .takeWhile { (r, c) -> r in 0..7 && c in 0..7 }
        .map { (r, c) -> r * 8 + c }
}

private fun table(steps: List<Pair<Int, Int>>) = Array(64) { square ->
    steps.flatMap { (r, c) -> walk(square, r, c, 1) }.toIntArray()
}

private val STRAIGHT = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
private val DIAGONAL = listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
private val KNIGHT_TO =
    table(listOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1))
private val KING_TO = table(STRAIGHT + DIAGONAL)

/** Capture squares of a pawn: [0] black, [1] white. */
private val PAWN_TO = arrayOf(table(listOf(1 to -1, 1 to 1)), table(listOf(-1 to -1, -1 to 1)))

/** Squares seen from each square per direction, nearest first: 0-3 straight, 4-7 diagonal. */
private val RAYS = (STRAIGHT + DIAGONAL)
    .map { (r, c) -> Array(64) { walk(it, r, c, 7).toIntArray() } }.toTypedArray()

private const val WHITE_SHORT = 1
private const val WHITE_LONG = 2
private const val BLACK_SHORT = 4
private const val BLACK_LONG = 8

/** Castling rights that survive a move from or to each square. */
private val CASTLING_KEPT = IntArray(64) { 15 }.also {
    it[60] = 15 - WHITE_SHORT - WHITE_LONG
    it[63] = 15 - WHITE_SHORT
    it[56] = 15 - WHITE_LONG
    it[4] = 15 - BLACK_SHORT - BLACK_LONG
    it[7] = 15 - BLACK_SHORT
    it[0] = 15 - BLACK_LONG
}

private val random = Random(2024)
private val PIECE_HASH = LongArray(13 * 64) { random.nextLong() }
private val CASTLING_HASH = LongArray(16) { random.nextLong() }
private val EP_HASH = LongArray(65) { random.nextLong() }
private val SIDE_HASH = random.nextLong()

/** Ints saved per move: move, captured piece, castling, en passant square, halfmove clock. */
private const val UNDO = 5

/**
 * A board with full move rules. Square 0 is a8 and 63 is h1.
 * Pieces are PAWN..KING, negative for black, and 0 is empty.
 */
class Position(fen: String = START) {
    val board = IntArray(64)
    var white = true
        private set
    var halfmoves = 0
        private set
    var ply = 0
        private set

    private var castling = 0

    /** Square behind a pawn that just moved two, only when it can legally be captured; else -1. */
    private var ep = -1
    private var hash = 0L
    private val kings = IntArray(2)
    private var undo = IntArray(UNDO * 256)
    private var hashes = LongArray(256)

    private var out = IntArray(0)
    private var count = 0

    init {
        val fields = fen.split(" ")
        var square = 0
        for (c in fields[0]) {
            when {
                c == '/' -> {}
                c.isDigit() -> square += c.digitToInt()
                else -> {
                    val piece = " pnbrqk".indexOf(c.lowercaseChar())
                    put(square++, if (c.isUpperCase()) piece else -piece)
                }
            }
        }
        white = fields[1] == "w"
        castling = "KQkq".indices.sumOf { if ("KQkq"[it] in fields[2]) 1 shl it else 0 }
        if (fields[3] != "-") ep = legalEp((8 - fields[3][1].digitToInt()) * 8 + (fields[3][0] - 'a'))
        halfmoves = fields[4].toInt()
    }

    val inCheck get() = attacked(king(white), !white)
    val lastMove get() = if (ply == 0) null else moveAt(ply - 1)

    fun king(ofWhite: Boolean) = kings[side(ofWhite)]
    fun moveAt(index: Int) = undo[index * UNDO]

    private fun side(isWhite: Boolean) = if (isWhite) 1 else 0

    private fun put(square: Int, piece: Int) {
        hash = hash xor PIECE_HASH[(board[square] + 6) * 64 + square] xor
            PIECE_HASH[(piece + 6) * 64 + square]
        board[square] = piece
        if (piece == KING) kings[1] = square else if (piece == -KING) kings[0] = square
    }

    fun attacked(square: Int, byWhite: Boolean): Boolean {
        val us = if (byWhite) 1 else -1
        for (s in PAWN_TO[side(!byWhite)][square]) if (board[s] == PAWN * us) return true
        for (s in KNIGHT_TO[square]) if (board[s] == KNIGHT * us) return true
        for (s in KING_TO[square]) if (board[s] == KING * us) return true
        for (d in 0..7) {
            val slider = if (d < 4) ROOK else BISHOP
            for (s in RAYS[d][square]) {
                val piece = board[s] * us
                if (piece == 0) continue
                if (piece == slider || piece == QUEEN) return true
                break
            }
        }
        return false
    }

    /** Fills [into] with moves that may leave the king in check, and returns how many. */
    fun generate(into: IntArray, capturesOnly: Boolean = false): Int {
        out = into
        count = 0
        val us = if (white) 1 else -1
        for (from in 0..63) {
            when (board[from] * us) {
                PAWN -> pawnMoves(from, us, capturesOnly)
                KNIGHT -> for (to in KNIGHT_TO[from]) step(from, to, us, capturesOnly)
                BISHOP -> slide(from, 4..7, us, capturesOnly)
                ROOK -> slide(from, 0..3, us, capturesOnly)
                QUEEN -> slide(from, 0..7, us, capturesOnly)
                KING -> {
                    for (to in KING_TO[from]) step(from, to, us, capturesOnly)
                    if (!capturesOnly) castlingMoves(from)
                }
            }
        }
        return count
    }

    private fun step(from: Int, to: Int, us: Int, capturesOnly: Boolean) {
        val target = board[to] * us
        if (target < 0 || target == 0 && !capturesOnly) out[count++] = moveOf(from, to)
    }

    private fun slide(from: Int, directions: IntRange, us: Int, capturesOnly: Boolean) {
        for (d in directions) {
            for (to in RAYS[d][from]) {
                step(from, to, us, capturesOnly)
                if (board[to] != 0) break
            }
        }
    }

    private fun pawnMoves(from: Int, us: Int, capturesOnly: Boolean) {
        for (to in PAWN_TO[side(white)][from]) {
            if (board[to] * us < 0 || to == ep) pawnMove(from, to)
        }
        val one = from - 8 * us
        if (board[one] != 0) return
        if (!capturesOnly || one / 8 == 0 || one / 8 == 7) pawnMove(from, one)
        val two = one - 8 * us
        if (!capturesOnly && from / 8 == (if (white) 6 else 1) && board[two] == 0) pawnMove(from, two)
    }

    private fun pawnMove(from: Int, to: Int) {
        if (to / 8 == 0 || to / 8 == 7) {
            for (piece in QUEEN downTo KNIGHT) out[count++] = moveOf(from, to, piece)
        } else {
            out[count++] = moveOf(from, to)
        }
    }

    private fun castlingMoves(king: Int) {
        val short = castling and (if (white) WHITE_SHORT else BLACK_SHORT) != 0 &&
            board[king + 1] == 0 && board[king + 2] == 0
        val long = castling and (if (white) WHITE_LONG else BLACK_LONG) != 0 &&
            board[king - 1] == 0 && board[king - 2] == 0 && board[king - 3] == 0
        if (!short && !long || inCheck) return
        // The landing square is checked like any other king move, after the move is made.
        if (short && !attacked(king + 1, !white)) out[count++] = moveOf(king, king + 2)
        if (long && !attacked(king - 1, !white)) out[count++] = moveOf(king, king - 2)
    }

    fun make(move: Int) {
        val from = fromOf(move)
        val to = toOf(move)
        val piece = board[from]
        val us = if (white) 1 else -1
        val pawn = piece == PAWN * us
        val captureSquare = if (pawn && to == ep) to + 8 * us else to
        val captured = board[captureSquare]

        if (ply == hashes.size) {
            hashes = hashes.copyOf(ply * 2)
            undo = undo.copyOf(undo.size * 2)
        }
        hashes[ply] = positionHash()
        val u = ply++ * UNDO
        undo[u] = move
        undo[u + 1] = captured
        undo[u + 2] = castling
        undo[u + 3] = ep
        undo[u + 4] = halfmoves

        put(captureSquare, 0)
        put(from, 0)
        put(to, if (promotionOf(move) != 0) promotionOf(move) * us else piece)
        if (piece == KING * us && abs(to - from) == 2) {
            put(rookFrom(from, to), 0)
            put((from + to) / 2, ROOK * us)
        }
        castling = castling and CASTLING_KEPT[from] and CASTLING_KEPT[to]
        halfmoves = if (pawn || captured != 0) 0 else halfmoves + 1
        white = !white
        ep = if (pawn && abs(to - from) == 16) legalEp((from + to) / 2) else -1
    }

    fun unmake() {
        val u = --ply * UNDO
        val move = undo[u]
        val from = fromOf(move)
        val to = toOf(move)
        castling = undo[u + 2]
        ep = undo[u + 3]
        halfmoves = undo[u + 4]
        white = !white
        val us = if (white) 1 else -1
        val piece = if (promotionOf(move) != 0) PAWN * us else board[to]
        put(to, 0)
        put(from, piece)
        put(if (piece == PAWN * us && to == ep) to + 8 * us else to, undo[u + 1])
        if (piece == KING * us && abs(to - from) == 2) {
            put((from + to) / 2, 0)
            put(rookFrom(from, to), ROOK * us)
        }
    }

    private fun rookFrom(from: Int, to: Int) = if (to > from) from + 3 else from - 4

    /** [target] if the side to move can legally capture en passant there, else -1. */
    private fun legalEp(target: Int): Int {
        val us = if (white) 1 else -1
        val pushed = target + 8 * us
        for (from in PAWN_TO[side(!white)][target]) {
            if (board[from] != PAWN * us) continue
            board[from] = 0
            board[pushed] = 0
            board[target] = PAWN * us
            val legal = !inCheck
            board[from] = PAWN * us
            board[pushed] = -PAWN * us
            board[target] = 0
            if (legal) return target
        }
        return -1
    }

    /** True if the side that just moved left its king in check. */
    fun illegal() = attacked(king(!white), white)

    fun legalMoves(): List<Int> {
        val moves = IntArray(MAX_MOVES)
        return moves.take(generate(moves)).filter {
            make(it)
            val legal = !illegal()
            unmake()
            legal
        }
    }

    private fun positionHash() =
        hash xor CASTLING_HASH[castling] xor EP_HASH[ep + 1] xor (if (white) SIDE_HASH else 0)

    /** How many times this position has occurred, counting now. */
    fun occurrences(): Int {
        val current = positionHash()
        // Nothing before the last capture or pawn move can match.
        return 1 + (ply - 2 downTo maxOf(0, ply - halfmoves) step 2).count { hashes[it] == current }
    }

    /** True if neither side could checkmate by any sequence of moves, for the standard cases. */
    fun insufficientMaterial(): Boolean {
        var knights = 0
        val bishops = IntArray(2)
        for (square in 0..63) {
            when (abs(board[square])) {
                PAWN, ROOK, QUEEN -> return false
                KNIGHT -> knights++
                BISHOP -> bishops[(square / 8 + square) % 2]++
            }
        }
        // One minor piece at most, or only bishops that all stand on one color.
        return knights + bishops.sum() <= 1 || knights == 0 && bishops.min() == 0
    }
}
