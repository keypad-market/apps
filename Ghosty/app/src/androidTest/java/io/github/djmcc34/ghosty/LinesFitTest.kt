package io.github.djmcc34.ghosty

import android.text.StaticLayout
import android.text.TextPaint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Measures every line with the phone's own font. */
@RunWith(AndroidJUnit4::class)
class LinesFitTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val metrics = context.resources.displayMetrics
    private val paint = TextPaint().apply { textSize = context.resources.getDimension(R.dimen.speech_text) }
    private val width = metrics.widthPixels - (24 * metrics.density).toInt() // margins and padding of the speech bubble

    private fun rows(text: String) = StaticLayout.Builder.obtain(text, 0, text.length, paint, width).build().lineCount

    @Test
    fun everyLineFits() {
        val longest = mapOf(
            "name" to "Wwwwwwwwwwww", "favorite" to "cinnamon candle", "food" to "cinnamon candle",
            "item" to "witch hat", "days" to "1000 days", "rooms" to "4 rooms",
        )
        val lines = parseLines(context.assets.open("lines.txt").bufferedReader().readText())
        val texts = lines.flatMap { line -> listOf(line.text) + line.answers.map { it.reply } }.map { fill(it, longest) }
        assertEquals(emptyList<String>(), texts.filter { rows(it) > 2 })
        val choices = lines.filter { it.answers.isNotEmpty() }.map { line -> line.answers.joinToString("   ") { it.label } }
        assertEquals(emptyList<String>(), choices.filter { rows(it) > 1 })
    }
}
