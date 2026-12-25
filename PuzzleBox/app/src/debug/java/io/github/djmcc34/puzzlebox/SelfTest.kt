package io.github.djmcc34.puzzlebox

import android.app.Activity
import android.os.Bundle
import android.util.Log
import kotlin.concurrent.thread

/** Debug only, started by adb: makes, saves, loads, draws and solves every size of every puzzle. */
class SelfTest : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        thread {
            var bad = 0
            for (puzzle in Puzzle.entries) {
                val list = Engine.open(Board(), puzzle.ordinal).let { h -> Engine.presets(h, SMALLEST_TILE, 238, 270).also { Engine.close(h) } }
                val codes = list.filterIndexed { i, _ -> i % 2 == 1 }
                if (puzzle.start !in codes) {
                    bad++
                    Log.i("selftest", "BAD ${puzzle.name} start ${puzzle.start} not in $codes")
                }
                for ((n, code) in codes.withIndex()) {
                    val from = System.nanoTime()
                    val first = Engine.open(Board(), puzzle.ordinal)
                    Engine.create(first, code)
                    val ms = (System.nanoTime() - from) / 1_000_000
                    val saved = Engine.save(first)
                    Engine.close(first)
                    val board = Board()
                    val h = Engine.open(board, puzzle.ordinal)
                    val loaded = Engine.load(h, saved)
                    val size = Engine.resize(h, 238, 270)
                    board.resize(size[0], size[1])
                    Engine.redraw(h)
                    val before = Engine.state(h)
                    val problem = Engine.solve(h)
                    Engine.redraw(h)
                    repeat(3) { Engine.tick(h, 5f) }
                    // Inertia only shows a route, and Pegs has no solver.
                    val solved = Engine.state(h) and Engine.SOLVED != 0
                    val ok = loaded && size[0] <= 238 && size[1] <= 270 && before and Engine.SOLVED == 0 &&
                        (solved || puzzle == Puzzle.INERTIA && problem == null || puzzle == Puzzle.PEGS)
                    if (!ok) bad++
                    Log.i("selftest", "${if (ok) "ok" else "BAD"} ${puzzle.name} '${list[n * 2]}' $code $ms ms ${size[0]}x${size[1]} $problem")
                    Engine.close(h)
                }
            }
            Log.i("selftest", "DONE bad=$bad")
        }
    }
}
