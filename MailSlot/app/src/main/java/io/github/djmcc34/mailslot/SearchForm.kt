package io.github.djmcc34.mailslot

import android.content.Context
import android.graphics.Color
import android.text.InputType

/** The screen for typing what to look for. The words stay for the next time. */
class SearchForm(context: Context, private val close: (words: String?) -> Unit) : Form(context) {
    private val words = field(InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, R.string.ok_search)

    init {
        content.addView(label(13f, DIM).apply { setText(R.string.words) })
        content.addView(words)
        content.addView(status)
        content.addView(label(14f, Color.WHITE).apply { setText(R.string.search_hint) })
        onOk(words, ::search)
        words.onChange { status.visibility = GONE }
    }

    fun open(folder: String) {
        title.text = context.getString(R.string.search_in, folder)
        status.visibility = GONE
        edit(words)
        words.selectAll()
    }

    private fun search() {
        val typed = words.text.toString().trim()
        if (typed.isEmpty()) return say(R.string.type_words)
        finish(typed)
    }

    private fun finish(typed: String?) {
        hideKeyboard()
        close(typed)
    }

    override fun leave() = finish(null)

    override fun showMenu() = choose(listOf(
        R.string.search to ::search,
        R.string.cancel to ::leave,
        R.string.help to { showText(context, context.getString(R.string.search_hint)) },
    ))
}
