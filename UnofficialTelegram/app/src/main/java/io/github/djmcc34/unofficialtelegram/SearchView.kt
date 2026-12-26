package io.github.djmcc34.unofficialtelegram

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.format.DateFormat
import android.view.KeyEvent
import org.drinkless.tdlib.TdApi

private const val ROWS = 6
private const val ROW = 45f

/** What was found, newest first: chats by name and then messages, or only the messages of one chat. */
class SearchView(context: Context, private val open: (chatId: Long, messageId: Long) -> Unit, private val closed: () -> Unit) : Screen(context) {
    private class Row(val chatId: Long, val messageId: Long, val title: String, val line: String, val date: Int)

    private val rows = ArrayList<Row>()
    private var turn = 0 // answers for an earlier search are ignored
    private var next: String? = null // where the next messages start; null when there are no more
    private var loading = false
    private var hidden = 0
    private var trouble: String? = null
    private var at = 0
    private var top = 0
    private var okDown = false
    private var released = false // the OK that started the search

    /** The chat that is searched, or 0 for all of them. */
    var chatId = 0L
        private set
    var query = ""
        private set

    /** True while there are results to come back to. */
    val waiting get() = query.isNotEmpty()

    fun start(chatId: Long, query: String) {
        turn++
        this.chatId = chatId
        this.query = query
        rows.clear()
        hidden = 0
        trouble = null
        at = 0
        okDown = false
        released = false
        loading = false
        next = ""
        if (chatId == 0L) {
            val mine = turn
            Telegram.ask(TdApi.SearchChats(query, null, 20)) { found, _ ->
                if (turn != mine) return@ask
                // Chats come first, also when messages were quicker.
                rows.addAll(0, found?.chatIds.orEmpty().toList().mapNotNull(Telegram.chats::get).filter(Telegram.chats::canShow)
                    .map { Row(it.id, 0, Telegram.chats.name(it), context.getString(R.string.a_chat), 0) })
                invalidate()
            }
        }
        more()
    }

    fun forget() {
        turn++
        query = ""
        rows.clear()
    }

    private fun LongArray?.orEmpty() = this ?: LongArray(0)

    private fun more() {
        val from = next ?: return
        if (loading) return
        loading = true
        val mine = turn
        val one = chatId
        fun take(messages: Array<TdApi.Message?>?, then: String?, error: TdApi.Error?) {
            if (turn != mine) return
            loading = false
            next = then?.ifEmpty { null }
            if (error != null) trouble = problem(error)
            for (m in messages.orEmpty().filterNotNull()) {
                val chat = Telegram.chats[m.chatId]
                if (chat == null || !Telegram.chats.canShow(chat)) hidden++ else {
                    val who = if (m.isOutgoing) context.getString(R.string.me) else Telegram.chats.name(m.senderId)
                    val group = Telegram.chats.isGroup(chat)
                    val title = if (one != 0L) who else Telegram.chats.name(chat)
                    val line = snippet(shown(m, Telegram.chats).line, query)
                    rows += Row(m.chatId, m.id, title, if (one == 0L && (group || m.isOutgoing)) "${who.substringBefore(' ')}: $line" else line, m.date)
                }
            }
            if (at > rows.size - 10) more() // also when nearly everything found was in channels
            invalidate()
        }
        if (one == 0L) Telegram.ask(TdApi.SearchMessages(null, query, from, 30, null, null, 0, 0)) { found, error -> take(found?.messages, found?.nextOffset, error) }
        else Telegram.ask(TdApi.SearchChatMessages(one, null, query, null, from.toLongOrNull() ?: 0, 0, 30, null)) { found, error ->
            take(found?.messages, found?.nextFromMessageId?.takeIf { it != 0L }?.toString(), error)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> at = (at - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_DOWN -> at = (at + 1).coerceAtMost(maxOf(0, rows.lastIndex))
            KeyEvent.KEYCODE_DPAD_LEFT -> at = (at - ROWS + 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> at = (at + ROWS - 1).coerceAtMost(maxOf(0, rows.lastIndex))
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                okDown = true
                openRow()
            }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) closed()
            else -> return super.onKeyDown(keyCode, event)
        }
        if (at > rows.size - 10) more()
        invalidate()
        return true
    }

    /** The phone's keyboard, just closed, still swallows the next press of OK. Then only letting go of it arrives here. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) return super.onKeyUp(keyCode, event)
        if (!okDown && released) openRow()
        okDown = false
        released = true
        return true
    }

    private fun openRow() {
        val row = rows.getOrNull(at) ?: return
        okDown = false // letting go happens in the chat
        open(row.chatId, row.messageId)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        fill.style = Paint.Style.FILL
        val note = trouble ?: when {
            loading || next != null -> context.getString(R.string.searching)
            hidden > 0 -> context.getString(R.string.found_hidden, hidden)
            rows.isEmpty() -> context.getString(R.string.found_nothing, query)
            else -> null
        }
        val all = rows.size + if (note != null) 1 else 0
        top = top.coerceIn(maxOf(0, at - ROWS + 1), at)
        if (at >= rows.lastIndex) top = maxOf(0, all - ROWS)
        val now = System.currentTimeMillis()
        val clock24 = DateFormat.is24HourFormat(context)
        for (i in top until minOf(all, top + ROWS)) {
            val y = 26 + (i - top) * ROW
            val row = rows.getOrNull(i)
            if (row == null) {
                draw(canvas, lines(note.orEmpty(), 13f, DIM, max = 2), 6 * unit, (y + 7) * unit)
                continue
            }
            val on = i == at
            if (on) {
                fill.color = SELECTED
                canvas.drawRect(0f, y * unit, width.toFloat(), (y + ROW - 1) * unit, fill)
            }
            fill.color = HEADER
            canvas.drawRect(0f, (y + ROW - 1) * unit, width.toFloat(), (y + ROW) * unit, fill)
            val weak = if (on) Color.BLACK else DIM
            val date = drawText(canvas, shortDate(row.date * 1000L, now, clock24), 234f, y + 14, 13f, weak, right = true)
            drawText(canvas, row.title, 6f, y + 14, 16f, if (on) Color.BLACK else Color.WHITE, room = 216 - date)
            drawText(canvas, row.line, 6f, y + 33, 14f, weak, room = 228f)
        }
        val trouble = connectionText()
        drawBars(canvas, "\"$query\"", if (trouble == 0) "" else context.getString(trouble), if (rows.isEmpty()) 0 else R.string.ok_open, R.string.back)
    }
}
