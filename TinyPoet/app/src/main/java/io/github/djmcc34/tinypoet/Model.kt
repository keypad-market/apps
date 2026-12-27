package io.github.djmcc34.tinypoet

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.tanh

/** The character transformer from train/model.py, read from poet.bin (see train/export.py). Not thread-safe: one user at a time. */
class Model(bytes: ByteArray) {
    val chars: String
    val d: Int
    val layers: Int
    val heads: Int
    val context: Int

    private class Layer(val ln1w: FloatArray, val ln1b: FloatArray, val qkv: FloatArray, val proj: FloatArray,
                        val ln2w: FloatArray, val ln2b: FloatArray, val up: FloatArray, val down: FloatArray)

    private val tok: FloatArray
    private val pos: FloatArray
    private val blocks: List<Layer>
    private val lnw: FloatArray
    private val lnb: FloatArray

    init {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4, Charsets.US_ASCII) == "TPM1") { "not a model file" }
        b.position(4)
        val vocab = b.int
        d = b.int; layers = b.int; heads = b.int; context = b.int
        chars = String(bytes, b.position(), vocab, Charsets.US_ASCII)
        b.position(b.position() + vocab)
        fun matrix(): FloatArray {
            val rows = b.int
            val cols = b.int
            val scale = FloatArray(rows) { b.float }
            return FloatArray(rows * cols) { b.get() * scale[it / cols] }
        }
        fun vector() = FloatArray(b.int) { b.float }
        tok = matrix()
        pos = matrix()
        blocks = List(layers) { Layer(vector(), vector(), matrix(), matrix(), vector(), vector(), matrix(), matrix()) }
        lnw = vector()
        lnb = vector()
    }

    val vocab get() = chars.length
    fun id(c: Char) = chars.indexOf(c)

    // The cache of keys and values, one row of d per position, and the work space for one step.
    private val keys = Array(layers) { FloatArray(context * d) }
    private val values = Array(layers) { FloatArray(context * d) }
    private val x = FloatArray(d)
    private val h = FloatArray(d)
    private val qkv = FloatArray(3 * d)
    private val att = FloatArray(d)
    private val hidden = FloatArray(4 * d)
    private val scores = FloatArray(context)
    val logits = FloatArray(chars.length)

    private val cores = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
    private val pool = if (cores > 1) Executors.newFixedThreadPool(cores - 1) { r -> Thread(r, "poet").apply { isDaemon = true } } else null

    /** How many characters are in the cache. Setting it lower forgets the ones after. */
    var position = 0
        set(value) { field = value.coerceIn(0, context) }

    /** Reads [token] at [position], moves on, and returns the logits for the next character. Call [position] = 0 to start again. */
    fun step(token: Int): FloatArray {
        check(position < context) { "context is full" }
        val p = position
        for (i in 0 until d) x[i] = tok[token * d + i] + pos[p * d + i]
        val hd = d / heads
        val scale = 1f / sqrt(hd.toFloat())
        for ((l, w) in blocks.withIndex()) {
            norm(x, w.ln1w, w.ln1b, h)
            times(w.qkv, h, qkv, d)
            System.arraycopy(qkv, d, keys[l], p * d, d)
            System.arraycopy(qkv, 2 * d, values[l], p * d, d)
            val k = keys[l]
            val v = values[l]
            for (head in 0 until heads) {
                val o = head * hd
                var max = Float.NEGATIVE_INFINITY
                for (t in 0..p) {
                    var s = 0f
                    for (i in 0 until hd) s += qkv[o + i] * k[t * d + o + i]
                    s *= scale
                    scores[t] = s
                    if (s > max) max = s
                }
                var sum = 0f
                for (t in 0..p) { scores[t] = exp(scores[t] - max); sum += scores[t] }
                for (i in 0 until hd) att[o + i] = 0f
                for (t in 0..p) {
                    val a = scores[t] / sum
                    for (i in 0 until hd) att[o + i] += a * v[t * d + o + i]
                }
            }
            times(w.proj, att, h, d)
            for (i in 0 until d) x[i] += h[i]
            norm(x, w.ln2w, w.ln2b, h)
            times(w.up, h, hidden, d)
            for (i in hidden.indices) hidden[i] = gelu(hidden[i])
            times(w.down, hidden, h, 4 * d)
            for (i in 0 until d) x[i] += h[i]
        }
        norm(x, lnw, lnb, h)
        times(tok, h, logits, d) // the output layer shares the embedding
        position = p + 1
        return logits
    }

    private fun norm(input: FloatArray, w: FloatArray, b: FloatArray, out: FloatArray) {
        var mean = 0f
        for (i in 0 until d) mean += input[i]
        mean /= d
        var variance = 0f
        for (i in 0 until d) { val e = input[i] - mean; variance += e * e }
        val inv = 1f / sqrt(variance / d + 1e-5f)
        for (i in 0 until d) out[i] = (input[i] - mean) * inv * w[i] + b[i]
    }

    /** out = m · v, with m stored by rows of [cols]. Big ones are shared out over all the phone's cores. */
    private fun times(m: FloatArray, v: FloatArray, out: FloatArray, cols: Int) {
        val pool = pool
        if (pool == null || out.size * cols < 30_000) return rows(m, v, out, cols, 0, out.size)
        val chunk = (out.size + cores - 1) / cores
        val done = CountDownLatch(cores - 1)
        for (t in 1 until cores) pool.execute {
            try { rows(m, v, out, cols, t * chunk, minOf(out.size, (t + 1) * chunk)) } finally { done.countDown() }
        }
        rows(m, v, out, cols, 0, chunk)
        done.await()
    }

    private fun rows(m: FloatArray, v: FloatArray, out: FloatArray, cols: Int, from: Int, until: Int) {
        for (r in from until until) {
            val o = r * cols
            var s0 = 0f; var s1 = 0f; var s2 = 0f; var s3 = 0f
            var c = 0
            while (c + 3 < cols) { // four at a time: about a third faster on this phone
                s0 += m[o + c] * v[c]; s1 += m[o + c + 1] * v[c + 1]; s2 += m[o + c + 2] * v[c + 2]; s3 += m[o + c + 3] * v[c + 3]
                c += 4
            }
            while (c < cols) { s0 += m[o + c] * v[c]; c++ }
            out[r] = (s0 + s1) + (s2 + s3)
        }
    }

    private fun gelu(z: Float) = 0.5f * z * (1f + tanh(0.7978846f * (z + 0.044715f * z * z * z)))
}
