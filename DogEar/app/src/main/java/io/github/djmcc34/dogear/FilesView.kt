package io.github.djmcc34.dogear

import android.content.Context
import android.text.format.Formatter
import android.view.KeyEvent
import io.github.djmcc34.shared.Row
import io.github.djmcc34.shared.RowsView
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.confirm
import io.github.djmcc34.shared.tell

/** The files that the app keeps, with a last row to add one. */
class FilesView(
    context: Context, private val books: Books,
    private val open: (Book) -> Unit, private val add: () -> Unit, private val leave: () -> Unit,
) : RowsView(context) {
    private val list get() = books.shelf.books

    override val title: String get() = context.getString(R.string.app_name)
    override val info get() = resources.getQuantityString(R.plurals.files, list.size, list.size)
    override val okHint: String get() = context.getString(if (selected < list.size) R.string.ok_open else R.string.ok_add)
    override val count get() = list.size + 1

    fun toTop() {
        selected = 0
        invalidate()
    }

    override fun open() = list.getOrNull(selected)?.let(open) ?: add()

    override fun back() = leave()

    override fun press(keyCode: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_POUND) return false
        add()
        return true
    }

    override fun showMenu() {
        val book = list.getOrNull(selected)
        choose(context, book?.name, buildList {
            add(context.getString(R.string.add) to add)
            if (book != null) add(context.getString(R.string.remove) to {
                confirm(context, context.getString(R.string.confirm_remove, book.name)) {
                    books.remove(book)
                    invalidate()
                }
            })
            add(context.getString(R.string.help) to { tell(context, context.getString(R.string.files_help)) })
        })
    }

    override fun row(i: Int): Row {
        val book = list.getOrNull(i) ?: return Row(context.getString(R.string.add_row))
        val size = Formatter.formatShortFileSize(context, book.size)
        return Row(book.name, when {
            book.kind == Kind.PICTURE -> size
            book.pages == 0 -> context.getString(R.string.new_size, size)
            book.kind == Kind.PDF -> context.getString(R.string.page_size, book.page + 1, book.pages, size)
            book.kind == Kind.TABLE -> if (book.pages > 1) context.getString(R.string.sheet_size, book.page + 1, book.pages, size) else size
            else -> context.getString(R.string.percent_size, book.top.toInt(), size)
        }, book.type.uppercase())
    }
}
