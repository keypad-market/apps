package io.github.djmcc34.unofficialtelegram

private val DATA = intArrayOf(19, 34, 55, 80, 108) // bytes that fit in versions 1 to 5, error correction level L
private val CHECK = intArrayOf(7, 10, 15, 20, 26)
private const val FORMAT = 0x77C4 // level L, mask 0

/**
 * The QR code for [text], as rows of dark (true) and light squares, without the white edge.
 * shortcut: at most 106 bytes, larger versions split the data in blocks; a login link is much shorter.
 */
fun qr(text: String): Array<BooleanArray> {
    val bytes = text.toByteArray()
    val version = DATA.indexOfFirst { bytes.size + 2 <= it } + 1
    require(version > 0) { "Too long for a QR code: ${bytes.size} bytes" }
    val size = 17 + 4 * version
    val dark = Array(size) { BooleanArray(size) }
    val fixed = Array(size) { BooleanArray(size) }
    fun set(x: Int, y: Int, on: Boolean) {
        if (x !in 0 until size || y !in 0 until size) return
        dark[y][x] = on
        fixed[y][x] = true
    }

    for (i in 0 until size) {
        set(6, i, i % 2 == 0)
        set(i, 6, i % 2 == 0)
    }
    for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4))
        for (dy in -4..4) for (dx in -4..4) set(cx + dx, cy + dy, maxOf(Math.abs(dx), Math.abs(dy)).let { it != 2 && it != 4 })
    if (version > 1)
        for (dy in -2..2) for (dx in -2..2) set(size - 7 + dx, size - 7 + dy, maxOf(Math.abs(dx), Math.abs(dy)) != 1)
    for (i in 0..14) {
        val on = FORMAT shr i and 1 == 1
        if (i < 8) set(8, if (i < 6) i else i + 1, on) else set(if (i == 8) 7 else 14 - i, 8, on)
        if (i < 8) set(size - 1 - i, 8, on) else set(8, size - 15 + i, on)
    }
    set(8, size - 8, true)

    val words = codewords(bytes, DATA[version - 1], CHECK[version - 1])
    var bit = 0
    for (right in (size - 1 downTo 8 step 2) + listOf(5, 3, 1)) for (step in 0 until size) for (x in right downTo right - 1) {
        val y = if (right + 1 and 2 == 0) size - 1 - step else step
        if (fixed[y][x]) continue
        val on = bit < words.size * 8 && words[bit / 8] shr (7 - bit % 8) and 1 == 1
        dark[y][x] = on != ((x + y) % 2 == 0)
        bit++
    }
    return dark
}

/** Mode and length, the text, filling up to [room] bytes, then [check] Reed-Solomon bytes. */
private fun codewords(bytes: ByteArray, room: Int, check: Int): IntArray {
    val half = listOf(4, bytes.size shr 4, bytes.size and 15) + bytes.flatMap { listOf(it.toInt() shr 4 and 15, it.toInt() and 15) } + 0
    val data = half.chunked(2) { it[0] * 16 + it[1] }.toMutableList()
    while (data.size < room) data += if ((data.size - bytes.size) % 2 == 0) 0xEC else 0x11

    var divisor = intArrayOf(1)
    var root = 1
    repeat(check) {
        divisor = IntArray(divisor.size + 1) { i ->
            (divisor.getOrElse(i) { 0 }) xor times(divisor.getOrElse(i - 1) { 0 }, root)
        }
        root = times(root, 2)
    }
    val rest = data.toIntArray().copyOf(room + check)
    for (i in 0 until room) {
        val factor = rest[i]
        for (j in divisor.indices) rest[i + j] = rest[i + j] xor times(divisor[j], factor)
    }
    return data.toIntArray() + rest.copyOfRange(room, room + check)
}

/** Multiplies in the QR code's number field, GF(256). */
private fun times(a: Int, b: Int): Int {
    var product = 0
    for (i in 7 downTo 0) {
        product = (product shl 1) xor (product shr 7) * 0x11D
        if (b shr i and 1 == 1) product = product xor a
    }
    return product
}
