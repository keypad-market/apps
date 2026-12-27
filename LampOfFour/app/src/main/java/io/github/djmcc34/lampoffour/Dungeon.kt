package io.github.djmcc34.lampoffour

const val MAP_WIDTH = 20
const val MAP_HEIGHT = 12
val DX = intArrayOf(0, 1, 0, -1) // north, east, south, west
val DY = intArrayOf(-1, 0, 1, 0)

/** A door in cell [x], [y] of a room. [to] is the room behind it, or -1 when nobody has looked. [inside] is what waits there. */
class Door(val x: Int, val y: Int, var to: Int, var inside: String)

class Room(val cells: List<Pair<Int, Int>>) {
    val doors = arrayOfNulls<Door>(4) // one on each side at most
    var content = "empty"
    var name = ""
    var done = false
}

/** The map, a room at a time. Every room can be reached, and there is always an unopened door until the last room is made. */
class Dungeon(private val tables: Tables, private val rng: Rng) {
    val rooms = ArrayList<Room>()
    private val grid = IntArray(MAP_WIDTH * MAP_HEIGHT) { -1 }

    private fun isFree(x: Int, y: Int) = x in 0 until MAP_WIDTH && y in 0 until MAP_HEIGHT && grid[y * MAP_WIDTH + x] < 0
    fun roomAt(x: Int, y: Int) = grid[y * MAP_WIDTH + x]

    init {
        put(listOf(9 to 6, 10 to 6), 4, -1, null)
        rooms[0].done = true
    }

    /** Draws a room, entered by [entry] on side [entrySide], and gives it up to [doors] new doors. The entry comes first: [meet] must not take its side. */
    private fun put(cells: List<Pair<Int, Int>>, doors: Int, entrySide: Int, entry: Door?): Int {
        val id = rooms.size
        val room = Room(cells)
        if (entry != null) room.doors[entrySide] = entry
        rooms += room
        for ((x, y) in cells) grid[y * MAP_WIDTH + x] = id
        rooms.forEachIndexed { i, other -> other.doors.forEachIndexed { side, d -> if (d != null && d.to < 0 && !isFree(d.x + DX[side], d.y + DY[side])) meet(i, side, d) } }
        val sides = (0..3).filter { room.doors[it] == null }.toMutableList()
        var more = doors
        while (more > 0 && sides.isNotEmpty()) if (addDoor(room, sides.removeAt(rng.below(sides.size)))) more--
        return id
    }

    /** A new room has been drawn right behind an unopened door: it leads there now, or it is walled up. */
    private fun meet(from: Int, side: Int, door: Door) {
        val to = roomAt(door.x + DX[side], door.y + DY[side])
        val back = (side + 2) % 4
        if (to >= 0 && to != from && rooms[to].doors[back] == null) {
            door.to = to
            rooms[to].doors[back] = Door(door.x + DX[side], door.y + DY[side], from, "")
        } else rooms[from].doors[side] = null
    }

    private fun addDoor(room: Room, side: Int): Boolean {
        val places = room.cells.filter { isFree(it.first + DX[side], it.second + DY[side]) }
        if (places.isEmpty()) return false
        val (x, y) = places[rng.below(places.size)]
        room.doors[side] = Door(x, y, -1, tables.contents[rng.die() + rng.die() - 2])
        return true
    }

    private fun isClosed() = rooms.none { r -> r.doors.any { it != null && it.to < 0 } }

    /** Goes through the unopened door on [side] of room [from] and draws what is behind it. */
    fun open(from: Int, side: Int, last: Boolean): Int {
        val door = rooms[from].doors[side]!!
        val x = door.x + DX[side]
        val y = door.y + DY[side]
        val roll = if (last) 10 else rng.die() + rng.die()
        val turn = rng.below(4)
        val places = (roll downTo 2).firstNotNullOf { size -> fits(tables.shapes[size - 2], turn, x, y).ifEmpty { null } }
        val more = if (last) 0 else intArrayOf(1, 1, 1, 2, 2, 3)[rng.die() - 1]
        val cells = places[rng.below(places.size)]
        door.to = rooms.size
        val id = put(cells, more, (side + 2) % 4, Door(x, y, from, ""))
        val room = rooms[id]
        room.content = door.inside
        if (last || isClosed() && rooms.asReversed().none { r -> (0..3).any { r.doors[it] == null && addDoor(r, it) } }) room.content = "last"
        return id
    }

    /** All ways to lay [shape], turned [turn] times, over the cell [x], [y] and on free paper. */
    private fun fits(shape: Shape, turn: Int, x: Int, y: Int): List<List<Pair<Int, Int>>> {
        var cells = shape.cells
        repeat(turn) { cells = cells.map { (cx, cy) -> -cy to cx } }
        return cells.map { (ax, ay) -> cells.map { (cx, cy) -> x + cx - ax to y + cy - ay } }.filter { all -> all.all { isFree(it.first, it.second) } }
    }
}
