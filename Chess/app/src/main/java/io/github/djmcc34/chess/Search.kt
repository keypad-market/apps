package io.github.djmcc34.chess

import kotlin.math.abs
import kotlin.random.Random

/** [noise] is the most a move's score is randomly raised by, in hundredths of a pawn. */
enum class Level(val depth: Int, val millis: Long, val noise: Int) {
    EASY(1, 4500, 90),
    MEDIUM(3, 4500, 0),
    HARD(30, 4500, 0),
}

private const val MATE = 100_000
private const val INFINITY = 1_000_000
private const val MAX_PLY = 100

private object Stopped : RuntimeException() {
    private fun readResolve(): Any = Stopped
    override fun fillInStackTrace(): Throwable = this
}

/** Picks one move. Runs on any thread, and [cancel] may be called from another. */
class Search(private val level: Level, private val random: Random = Random.Default) {
    @Volatile
    private var cancelled = false
    private lateinit var position: Position
    private val deadline = System.nanoTime() + level.millis * 1_000_000
    private var nodes = 0
    private val moves = Array(MAX_PLY) { IntArray(MAX_MOVES) }
    private val order = Array(MAX_PLY) { IntArray(MAX_MOVES) }

    /** The last quiet move that refuted something at each ply; often works against siblings too. */
    private val killers = IntArray(MAX_PLY)

    fun cancel() {
        cancelled = true
    }

    /** The best move found before the depth, time or cancel stops it. Leaves [from] changed. */
    fun bestMove(from: Position): Int {
        position = from
        val roots = from.legalMoves().shuffled(random).sortedByDescending { priority(it, 0) }.toMutableList()
        var best = roots.first()
        if (roots.size == 1) return best
        try {
            for (depth in 1..level.depth) {
                var alpha = -INFINITY
                for (move in roots) {
                    position.make(move)
                    // Noise needs exact scores, so then every move gets the full window.
                    val floor = if (level.noise == 0) alpha else -INFINITY
                    val score = -search(depth - 1, -INFINITY, -floor, 1) + random.nextInt(level.noise + 1)
                    position.unmake()
                    if (score > alpha) {
                        alpha = score
                        best = move
                    }
                }
                if (abs(alpha) > MATE - MAX_PLY) break
                roots.remove(best)
                roots.add(0, best)
            }
        } catch (_: Stopped) {
            // The previous best is searched first, so a cut-off round can only have improved on it.
        }
        return best
    }

    private fun search(depth: Int, alphaIn: Int, beta: Int, ply: Int): Int {
        if (nodes++ and 255 == 0 && (cancelled || System.nanoTime() > deadline)) throw Stopped
        val check = position.inCheck
        if (position.occurrences() > 1) return 0
        if (position.halfmoves >= 100 && !(check && position.legalMoves().isEmpty())) return 0
        if (ply == MAX_PLY - 1) return evaluate(position)

        // Past the depth limit only captures and promotions are tried, unless in check.
        val capturesOnly = depth <= 0 && !check
        var best = -INFINITY
        if (capturesOnly) {
            best = evaluate(position)
            if (best >= beta) return best
        }
        var alpha = maxOf(alphaIn, best)
        val list = moves[ply]
        val scores = order[ply]
        val count = position.generate(list, capturesOnly)
        for (i in 0 until count) scores[i] = priority(list[i], ply)

        var anyLegal = false
        for (i in 0 until count) {
            var top = i
            for (j in i + 1 until count) if (scores[j] > scores[top]) top = j
            val move = list[top]
            list[top] = list[i]
            scores[top] = scores[i]

            val quiet = position.board[toOf(move)] == 0
            position.make(move)
            if (position.illegal()) {
                position.unmake()
                continue
            }
            anyLegal = true
            // Checks are searched one deeper, so they cannot hide a loss past the limit.
            val score = -search(if (check && depth > 0) depth else depth - 1, -beta, -alpha, ply + 1)
            position.unmake()
            if (score > best) best = score
            if (score > alpha) alpha = score
            if (alpha >= beta) {
                if (quiet) killers[ply] = move
                break
            }
        }
        if (anyLegal || capturesOnly) return best
        return if (check) ply - MATE else 0
    }

    /** Good captures first: the most valuable victim, then the least valuable attacker. */
    private fun priority(move: Int, ply: Int): Int {
        val victim = abs(position.board[toOf(move)])
        return when {
            victim != 0 || promotionOf(move) != 0 ->
                1000 + (victim + promotionOf(move)) * 10 - abs(position.board[fromOf(move)])
            move == killers[ply] -> 500
            else -> 0
        }
    }
}

private val VALUE = intArrayOf(0, 100, 320, 330, 500, 900, 0)

// Position bonuses from White's side, a8 first. Black reads them mirrored.
private val PAWN_BONUS = intArrayOf(
    0, 0, 0, 0, 0, 0, 0, 0,
    50, 50, 50, 50, 50, 50, 50, 50,
    10, 10, 20, 30, 30, 20, 10, 10,
    5, 5, 10, 25, 25, 10, 5, 5,
    0, 0, 0, 20, 20, 0, 0, 0,
    5, -5, -10, 0, 0, -10, -5, 5,
    5, 10, 10, -20, -20, 10, 10, 5,
    0, 0, 0, 0, 0, 0, 0, 0,
)
private val KNIGHT_BONUS = intArrayOf(
    -50, -40, -30, -30, -30, -30, -40, -50,
    -40, -20, 0, 0, 0, 0, -20, -40,
    -30, 0, 10, 15, 15, 10, 0, -30,
    -30, 5, 15, 20, 20, 15, 5, -30,
    -30, 0, 15, 20, 20, 15, 0, -30,
    -30, 5, 10, 15, 15, 10, 5, -30,
    -40, -20, 0, 5, 5, 0, -20, -40,
    -50, -40, -30, -30, -30, -30, -40, -50,
)
private val BISHOP_BONUS = intArrayOf(
    -20, -10, -10, -10, -10, -10, -10, -20,
    -10, 0, 0, 0, 0, 0, 0, -10,
    -10, 0, 5, 10, 10, 5, 0, -10,
    -10, 5, 5, 10, 10, 5, 5, -10,
    -10, 0, 10, 10, 10, 10, 0, -10,
    -10, 10, 10, 10, 10, 10, 10, -10,
    -10, 5, 0, 0, 0, 0, 5, -10,
    -20, -10, -10, -10, -10, -10, -10, -20,
)
private val ROOK_BONUS = intArrayOf(
    0, 0, 0, 0, 0, 0, 0, 0,
    5, 10, 10, 10, 10, 10, 10, 5,
    -5, 0, 0, 0, 0, 0, 0, -5,
    -5, 0, 0, 0, 0, 0, 0, -5,
    -5, 0, 0, 0, 0, 0, 0, -5,
    -5, 0, 0, 0, 0, 0, 0, -5,
    -5, 0, 0, 0, 0, 0, 0, -5,
    0, 0, 0, 5, 5, 0, 0, 0,
)
private val QUEEN_BONUS = intArrayOf(
    -20, -10, -10, -5, -5, -10, -10, -20,
    -10, 0, 0, 0, 0, 0, 0, -10,
    -10, 0, 5, 5, 5, 5, 0, -10,
    -5, 0, 5, 5, 5, 5, 0, -5,
    0, 0, 5, 5, 5, 5, 0, -5,
    -10, 5, 5, 5, 5, 5, 0, -10,
    -10, 0, 5, 0, 0, 0, 0, -10,
    -20, -10, -10, -5, -5, -10, -10, -20,
)
private val KING_BONUS = intArrayOf(
    -30, -40, -40, -50, -50, -40, -40, -30,
    -30, -40, -40, -50, -50, -40, -40, -30,
    -30, -40, -40, -50, -50, -40, -40, -30,
    -30, -40, -40, -50, -50, -40, -40, -30,
    -20, -30, -30, -40, -40, -30, -30, -20,
    -10, -20, -20, -20, -20, -20, -20, -10,
    20, 20, 0, 0, 0, 0, 20, 20,
    20, 30, 10, 0, 0, 10, 30, 20,
)
private val KING_ENDGAME_BONUS = intArrayOf(
    -50, -40, -30, -20, -20, -30, -40, -50,
    -30, -20, -10, 0, 0, -10, -20, -30,
    -30, -10, 20, 30, 30, 20, -10, -30,
    -30, -10, 30, 40, 40, 30, -10, -30,
    -30, -10, 30, 40, 40, 30, -10, -30,
    -30, -10, 20, 30, 30, 20, -10, -30,
    -30, -30, 0, 0, 0, 0, -30, -30,
    -50, -30, -30, -30, -30, -30, -30, -50,
)
private val BONUS =
    arrayOf(IntArray(64), PAWN_BONUS, KNIGHT_BONUS, BISHOP_BONUS, ROOK_BONUS, QUEEN_BONUS, IntArray(64))

/** Pieces besides pawns, both sides together, below which kings should come out. */
private const val ENDGAME = 2600

/** Material and piece positions, from the view of the side to move. */
fun evaluate(position: Position): Int {
    if (position.insufficientMaterial()) return 0
    var score = 0
    var officers = 0
    for (square in 0..63) {
        val piece = position.board[square]
        if (piece > 0) {
            score += VALUE[piece] + BONUS[piece][square]
            if (piece != PAWN) officers += VALUE[piece]
        } else if (piece < 0) {
            score -= VALUE[-piece] + BONUS[-piece][square xor 56]
            if (piece != -PAWN) officers += VALUE[-piece]
        }
    }
    val king = if (officers <= ENDGAME) KING_ENDGAME_BONUS else KING_BONUS
    score += king[position.king(true)] - king[position.king(false) xor 56]
    return if (position.white) score else -score
}
