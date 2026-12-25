package io.github.djmcc34.puzzlebox

/** Simon Tatham's puzzle engine; see android.c. A handle is one open puzzle. */
object Engine {
    const val UP = 0x209
    const val DOWN = 0x20A
    const val LEFT = 0x20B
    const val RIGHT = 0x20C
    const val SELECT = 0x20D
    const val SELECT2 = 0x20E
    const val UNDO = 0x213
    const val REDO = 0x214
    const val KEYPAD = 0x4000
    const val CLEAR = 8

    const val CAN_UNDO = 1
    const val CAN_REDO = 2
    const val SOLVED = 4
    const val LOST = 8
    const val MOVING = 16

    init {
        System.loadLibrary("puzzlebox")
    }

    external fun open(board: Board, game: Int): Long
    external fun close(handle: Long)

    /** Title and code, in turn, of each size whose squares are at least [tile] pixels in this area. */
    external fun presets(handle: Long, tile: Int, w: Int, h: Int): Array<String>
    external fun create(handle: Long, code: String)
    external fun save(handle: Long): ByteArray
    external fun load(handle: Long, saved: ByteArray): Boolean
    external fun resize(handle: Long, w: Int, h: Int): IntArray
    external fun redraw(handle: Long)
    external fun key(handle: Long, key: Int)
    external fun tick(handle: Long, seconds: Float)
    external fun restart(handle: Long)

    /** Null when solved, else the reason why not. */
    external fun solve(handle: Long): String?
    external fun state(handle: Long): Int
    external fun label(handle: Long, key: Int): String
}
