package io.github.djmcc34.klmchat

import org.junit.Assert.assertEquals
import org.junit.Test

class WordsTest {
    private fun check(source: String, text: String, vararg bold: String) {
        val s = styled(source)
        assertEquals(text, s.text)
        assertEquals(bold.toList(), s.bold.map { s.text.substring(it) })
    }

    @Test fun half_letters_wait() {
        val bytes = "Hi 😊".toByteArray()
        assertEquals(listOf("Hi ", "Hi ", "Hi ", "Hi 😊"), (4..7).map { whole(bytes.copyOf(it)) })
    }

    @Test fun plain_text_stays() = check("Hi Anna,\n\nI'm sick. 2 * 3 = 6", "Hi Anna,\n\nI'm sick. 2 * 3 = 6")

    @Test fun signs_become_style() = check(
        "### Dinner\n---\n\n1. **Tuna Pasta**  \n   - creamy\n* quick **and** good",
        "Dinner\n\n1. Tuna Pasta\n   • creamy\n• quick and good", "Dinner", "Tuna Pasta", "and")

    /** The text grows piece by piece; no step may fail. */
    @Test fun unfinished_text() {
        val text = "# A **b** c\n\n**d\n---\n- **e**"
        for (i in 0..text.length) styled(text.take(i)).run { bold.forEach { this.text.substring(it) } }
        check("say **it", "say it", "it")
        check("", "")
    }
}
