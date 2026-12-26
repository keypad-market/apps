package io.github.djmcc34.unofficialtelegram

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import org.drinkless.tdlib.TdApi

private const val ROWS = 6
private const val ROW = 45f
private const val WIDEST = 214f // of the text in a bubble
private val NAMES = intArrayOf(0xFF9AD1FF.toInt(), 0xFFFFB38A.toInt(), 0xFFA5E6A0.toInt(), 0xFFE6B3FF.toInt())

/** How often to look for new messages, and what it costs. */
private class Time(val minutes: Int, val name: Int, val cost: Int)

private val TIMES = listOf(
    Time(ALWAYS, R.string.every_always, R.string.cost_always),
    Time(5, R.string.every_5, R.string.cost_5),
    Time(15, R.string.every_15, R.string.cost_15),
    Time(30, R.string.every_30, R.string.cost_30),
    Time(0, R.string.every_off, 0),
)

/** The list of chats, and one open chat. */
class MainView(context: Context) : Screen(context), WriteBox.Keys {
    /** Lies over the bottom of this view while a chat is open. */
    val box = WriteBox(context, this)

    /** How much of the messages' place the box and the keyboard take, in pixels. */
    private var covered = 0
    override val page get() = super.page - covered

    /** A photo or voice message, typing what to search for, and what was found. Each lies over this view, one at a time. */
    val media = MediaView(context) { over(null) }
    private val asker: AskForm = AskForm(context, { showText(context, context.getString(R.string.search_help)) }) { over(null) }
    private val results: SearchView = SearchView(context, ::openFound, ::closeResults)
    private var above: View? = null
    val parts: List<View> get() = listOf(this, box, asker, results, media)

    init {
        for (v in listOf(asker, results, media)) v.visibility = GONE
        box.addOnLayoutChangeListener { _, _, top, _, _, _, _, _, _ -> cover(if (box.visibility == VISIBLE) height - foot - top else 0) }
    }

    /** A message, laid out. Sizes are in pixels. [stamp] is null for events. */
    private class Laid(val message: TdApi.Message, val content: TdApi.MessageContent, val info: TdApi.MessageInteractionInfo?, val layout: StaticLayout, val stamp: String?, val height: Float, val width: Float)

    private var selectedChat = 0L
    private var top = 0
    private var selected = 0L // the message; 0 until the chat has loaded
    private var y = 0f // of the top of the selected message, below the title bar
    private var wasLast = false
    private val laid = HashMap<Long, Laid>()
    private var seen: List<Long> = emptyList()
    private var status: Int = 0

    private val messages get() = Telegram.history?.messages.orEmpty()
    private val gap get() = 5 * unit

    /** Something changed in TDLib. */
    fun changed() {
        val h = Telegram.history
        if (h != null && height > 0) follow(h)
        // A deleted photo must not stay on the screen.
        val opened = media.message
        if (opened != null && h != null && h.chatId == opened.chatId && h.indexOf(opened.id) < 0) media.close()
        invalidate()
        above?.invalidate()
    }

    /** Shows [view] over this one, or nothing. */
    private fun over(view: View?) {
        if (box.active) box.leave()
        if (view != asker) asker.hide()
        above = view
        for (v in listOf(asker, results, media)) v.visibility = if (v == view) VISIBLE else GONE
        (view ?: this).requestFocus()
        seen = emptyList()
        invalidate()
    }

    /** The app isn't on the screen any more. */
    fun pause() {
        box.save()
        media.pause()
    }

    /** The owner logged out. */
    fun leave() {
        box.close()
        media.close()
        closeResults()
    }

    // === SECTION: Keys ===

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        status = 0
        val open = Telegram.history != null
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> if (open) step(-1) else stepChat(-1, first)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (!open) stepChat(1, first) else if (!step(1) && first) write()
            KeyEvent.KEYCODE_DPAD_LEFT -> if (open) repeat(4) { step(-1) } else pageChats(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (open) repeat(4) { step(1) } else pageChats(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) if (open) ok() else Telegram.chats.shown().getOrNull(chatAt())?.let { openChat(it) }
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> if (first && open) write()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) menu()
            KeyEvent.KEYCODE_BACK -> if (first) if (open) back() else (context as Activity).finish()
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    override fun menu() = showMenu(context, buildList {
        if (box.active) {
            if (!box.isEmpty) add(R.string.send to box::send)
            add(R.string.new_line to box::newLine)
            if (box.isReply) add(R.string.no_reply to { box.replyTo(null) })
            if (!box.isEmpty) add(R.string.keep_close to ::back)
            add(R.string.search_chat to { askSearch(Telegram.history?.let { Telegram.chats[it.chatId] }) })
            add(R.string.help to { showText(context, context.getString(R.string.write_help)) })
            return@buildList
        }
        val chat = Telegram.history?.let { Telegram.chats[it.chatId] }
        val m = messages.getOrNull(index())
        if (chat != null && Telegram.chats.canWrite(chat)) {
            add(R.string.write to ::write)
            if (m != null && shown(m, Telegram.chats).kind != Kind.EVENT) add(R.string.reply to { reply(m) })
        }
        if (chat != null && m != null) add(R.string.delete to { askDelete(chat, m) })
        add((if (chat == null) R.string.search else R.string.search_chat) to { askSearch(chat) })
        if (chat == null) add(R.string.settings to ::settings)
        if (chat == null) add(R.string.log_out to {
            val offline = Telegram.connection !is TdApi.ConnectionStateReady
            confirmNo(context, context.getString(if (offline) R.string.confirm_log_out_offline else R.string.confirm_log_out)) {
                closeChat()
                Telegram.logOut()
            }
        })
        add(R.string.help to { showText(context, context.getString(R.string.help_text)) })
    })

    private fun settings() = Telegram.ask(TdApi.GetStorageStatisticsFast()) { space, error ->
        if (space == null) return@ask say(problem(error ?: return@ask))
        if (!isAttachedToWindow) return@ask
        val now = context.getString(TIMES.first { it.minutes == Notices.every(context) }.name)
        choose(context, context.getString(R.string.space, bytesText(space.filesSize), bytesText(space.databaseSize), now), listOf(
            R.string.ok to {},
            R.string.notices to ::askNotices,
            R.string.clear_cache to { Telegram.clear(0) { say(if (it == null) context.getString(R.string.cache_cleared) else problem(it)) } },
        ))
    }

    private fun askNotices() {
        val every = Notices.every(context)
        choose(context, context.getString(R.string.notices_ask), TIMES.map { time ->
            time.name to { if (time.minutes == 0) Notices.set(context, 0) else choose(context, context.getString(time.cost) + "\n\n" + context.getString(R.string.cost_all), listOf(
                R.string.turn_on to {
                    Notices.set(context, time.minutes)
                    Notices.askAndroid(context as Activity)
                },
                R.string.back to ::askNotices,
            )) }
        }, TIMES.indexOfFirst { it.minutes == if (every == 0) 15 else every })
    }

    // === SECTION: Searching ===

    private fun askSearch(chat: TdApi.Chat?) {
        over(asker)
        val where = if (chat == null) context.getString(R.string.search_all) else context.getString(R.string.search_in, Telegram.chats.name(chat))
        asker.show(Question(where, context.getString(R.string.search_hint), InputType.TYPE_CLASS_TEXT, title = R.string.search, ok = R.string.ok_search) {
            results.start(chat?.id ?: 0, it.trim())
            over(results)
        })
    }

    private fun openFound(chatId: Long, messageId: Long) {
        over(null)
        val chat = Telegram.chats[chatId] ?: return
        if (Telegram.history?.chatId != chatId) openChat(chat, messageId) else {
            Telegram.jump(messageId)
            goTo(messageId)
        }
    }

    /** From a notification. */
    fun openNew(chat: TdApi.Chat) {
        leave()
        if (Telegram.history != null) closeChat()
        openChat(chat)
    }

    /** Puts a message that isn't loaded yet near the middle of the screen. */
    private fun goTo(id: Long) {
        selected = id
        wasLast = false
        y = page / 3f
    }

    private fun closeResults() {
        results.forget()
        over(null)
    }

    // === SECTION: The list of chats ===

    private fun chatAt(): Int = Telegram.chats.shown().indexOfFirst { it.id == selectedChat }.coerceAtLeast(0)

    private fun stepChat(by: Int, wrap: Boolean) {
        val chats = Telegram.chats.shown()
        if (chats.isEmpty()) return
        // Holding the key stops at the end instead of going round.
        val next = if (wrap) Math.floorMod(chatAt() + by, chats.size) else (chatAt() + by).coerceIn(0, chats.lastIndex)
        selectedChat = chats[next].id
        if (next > chats.size - 15) Telegram.loadChats()
    }

    private fun pageChats(by: Int) {
        val chats = Telegram.chats.shown()
        if (chats.isEmpty()) return
        val next = (chatAt() + by * (ROWS - 1)).coerceIn(0, chats.lastIndex)
        selectedChat = chats[next].id
        if (next > chats.size - 15) Telegram.loadChats()
    }

    private fun openChat(chat: TdApi.Chat, at: Long = 0) {
        selectedChat = chat.id
        selected = 0
        seen = emptyList()
        laid.clear()
        cover(0) // the box says how much it takes once it is there
        Telegram.open(chat, at)
        if (at != 0L) goTo(at)
        if (!Telegram.chats.canWrite(chat)) return
        box.open(chat)
        if (chat.unreadCount == 0 && at == 0L) box.enter() // else the new messages come first
    }

    private fun closeChat() {
        box.close()
        requestFocus()
        Telegram.closeChat()
        laid.clear()
    }

    private fun drawChats(canvas: Canvas) {
        val chats = Telegram.chats.shown()
        val at = chatAt()
        if (chats.isNotEmpty() && selectedChat == 0L) selectedChat = chats[0].id
        val note = note()
        val rows = chats.size + if (note != null) 1 else 0
        top = top.coerceIn(maxOf(0, at - ROWS + 1), at)
        if (at == chats.lastIndex) top = maxOf(0, rows - ROWS)
        if (chats.isEmpty()) {
            val text = note ?: context.getString(if (Telegram.allChatsLoaded) R.string.no_chats else R.string.loading)
            return draw(canvas, lines(text, 15f, Color.WHITE), 6 * unit, bar + 16 * unit)
        }
        val now = System.currentTimeMillis()
        val clock24 = DateFormat.is24HourFormat(context)
        for (i in top until minOf(rows, top + ROWS)) {
            val y = 26 + (i - top) * ROW
            val chat = chats.getOrNull(i)
            if (chat == null) {
                draw(canvas, lines(note.orEmpty(), 13f, DIM, max = 2), 6 * unit, (y + 7) * unit)
                continue
            }
            val on = chat.id == selectedChat
            if (on) {
                fill.color = SELECTED
                canvas.drawRect(0f, y * unit, width.toFloat(), (y + ROW - 1) * unit, fill)
            }
            fill.color = HEADER
            canvas.drawRect(0f, (y + ROW - 1) * unit, width.toFloat(), (y + ROW) * unit, fill)
            val strong = if (on) Color.BLACK else Color.WHITE
            val weak = if (on) Color.BLACK else DIM
            val unread = chat.unreadCount > 0
            val last = chat.lastMessage
            val date = drawText(canvas, shortDate((last?.date ?: 0) * 1000L, now, clock24), 234f, y + 14, 13f, weak, right = true)
            val group = Telegram.chats.isGroup(chat)
            if (group) drawPeople(canvas, 6f, y + 7, weak)
            val x = if (group) 27f else 6f
            drawText(canvas, Telegram.chats.name(chat), x, y + 14, 16f, strong, bold = unread, room = 222 - x - date)
            val count = if (unread) drawCount(canvas, chat.unreadCount, y + 33, if (on) Color.BLACK else Color.WHITE, if (on) SELECTED else Color.BLACK) else 0f
            val draft = (chat.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty()
            val line = if (draft.isNotEmpty()) context.getString(R.string.draft, draft.replace('\n', ' ')) else last?.let { preview(it, group) }
            if (line != null) drawText(canvas, line, 6f, y + 33, 14f, if (unread) strong else weak, room = 224 - count)
        }
    }

    /** What the list doesn't show, for its last line. */
    private fun note(): String? {
        if (!Telegram.allChatsLoaded) return null
        val left = Telegram.chats.left()
        val archived = Telegram.chats.archived
        return listOfNotNull(
            if (left > 0) context.getString(R.string.left_out, left) else null,
            if (archived > 0) context.getString(R.string.archived, archived) else null,
        ).joinToString(" ").ifEmpty { null }
    }

    private fun preview(m: TdApi.Message, group: Boolean): String {
        val shown = shown(m, Telegram.chats)
        return when {
            shown.kind == Kind.EVENT -> shown.line
            m.isOutgoing -> context.getString(R.string.you, shown.line)
            group -> Telegram.chats.name(m.senderId).substringBefore(' ') + ": " + shown.line
            else -> shown.line
        }
    }

    /** Two heads: this is a group. */
    private fun drawPeople(canvas: Canvas, x: Float, y: Float, color: Int) {
        fill.color = color
        fill.isAntiAlias = true
        for (dx in intArrayOf(0, 9)) {
            canvas.drawCircle((x + dx + 4) * unit, (y + 3) * unit, 3 * unit, fill)
            canvas.drawArc((x + dx) * unit, (y + 7) * unit, (x + dx + 8) * unit, (y + 19) * unit, 180f, 180f, true, fill)
        }
    }

    private fun drawCount(canvas: Canvas, count: Int, y: Float, back: Int, front: Int): Float {
        val text = if (count > 999) "999+" else "$count"
        val wide = maxOf(18f, textWidth(text, 13f, bold = true) + 11)
        fill.color = back
        fill.isAntiAlias = true
        canvas.drawRoundRect((234 - wide) * unit, (y - 9) * unit, 234 * unit, (y + 9) * unit, 9 * unit, 9 * unit, fill)
        drawText(canvas, text, 234 - wide / 2 - textWidth(text, 13f, bold = true) / 2, y, 13f, front, bold = true)
        return wide + 6
    }

    // === SECTION: One chat ===

    private fun failed(m: TdApi.Message?) = m?.sendingState as? TdApi.MessageSendingStateFailed

    private fun ok() {
        val chat = Telegram.history?.let { Telegram.chats[it.chatId] } ?: return
        val m = messages.getOrNull(index())
        when {
            m != null && failed(m) != null -> sendAgain(m, failed(m)!!)
            m != null && shown(m, Telegram.chats).kind != Kind.EVENT -> openSheet(chat, m)
            Telegram.chats.canWrite(chat) -> write()
            else -> status = R.string.cannot_write
        }
    }

    private var asking = false

    /** Emojis to react with, and "Reply": whatever is allowed for this message. */
    private fun openSheet(chat: TdApi.Chat, m: TdApi.Message) {
        if (asking) return
        asking = true
        Telegram.ask(TdApi.GetMessageAvailableReactions(m.chatId, m.id, EMOJIS_IN_ROW)) { found, _ ->
            asking = false
            check(m) { can ->
                val mine = myReactions(m)
                val paint = Paint()
                val emojis = (mine + found?.let(::freeReactions).orEmpty()).distinct().filter { paint.hasGlyph(coloured(it)) }
                val actions = buildList {
                    val kind = shown(m, Telegram.chats).kind
                    if (kind == Kind.PHOTO) add(R.string.open_photo to { openMedia(m) })
                    if (kind == Kind.VOICE) add(R.string.play to { openMedia(m) })
                    if (can.canBeReplied && Telegram.chats.canWrite(chat)) add(R.string.reply to {
                        box.replyTo(m)
                        write()
                    })
                }
                if (emojis.isEmpty() && actions.isEmpty()) return@check say(context.getString(R.string.nothing_possible))
                Sheet(context, emojis, mine, actions) { react(m, it) }.show()
            }
        }
    }

    private fun openMedia(m: TdApi.Message) {
        over(media)
        media.open(m)
    }

    private fun react(m: TdApi.Message, emoji: String) {
        val type = TdApi.ReactionTypeEmoji(emoji)
        val request = if (emoji in myReactions(m)) TdApi.RemoveMessageReaction(m.chatId, m.id, type) else TdApi.AddMessageReaction(m.chatId, m.id, type, false, true)
        Telegram.ask(request) { _, error -> if (error != null) say(problem(error)) }
    }

    private fun sendAgain(m: TdApi.Message, failed: TdApi.MessageSendingStateFailed) {
        val why = context.getString(R.string.not_sent_why, problem(failed.error))
        if (!failed.canRetry) return showText(context, why)
        confirmNo(context, why + "\n\n" + context.getString(R.string.send_again)) {
            Telegram.ask(TdApi.ResendMessages(m.chatId, longArrayOf(m.id), null, 0)) { _, error -> if (error != null) say(problem(error)) }
        }
    }

    /** Only while this screen is still there. */
    private fun say(text: String) {
        if (isAttachedToWindow) showText(context, text)
    }

    /** Asks TDLib what can be done with a message, and goes on if its chat is still open. */
    private fun check(m: TdApi.Message, then: (TdApi.MessageProperties) -> Unit) =
        Telegram.ask(TdApi.GetMessageProperties(m.chatId, m.id)) { can, error ->
            if (Telegram.history?.chatId != m.chatId || !isAttachedToWindow) return@ask
            if (can != null) then(can) else if (error != null) say(problem(error))
        }

    private fun reply(m: TdApi.Message) = check(m) {
        if (!it.canBeReplied) return@check say(context.getString(R.string.cannot_reply))
        box.replyTo(m)
        write()
    }

    private fun askDelete(chat: TdApi.Chat, m: TdApi.Message) = check(m) { can ->
        val chats = Telegram.chats
        val line = shown(m, chats).line
        val others = when {
            chats.isSaved(chat) -> ""
            !can.canBeDeletedForAllUsers -> context.getString(R.string.delete_mine_only)
            chats.isGroup(chat) -> context.getString(R.string.delete_all_group, chats.memberCount(chat))
            else -> context.getString(R.string.delete_all_private, chats.name(chat))
        }
        if (!can.canBeDeletedForAllUsers && !can.canBeDeletedOnlyForSelf) return@check say(context.getString(R.string.cannot_delete))
        choose(context, context.getString(R.string.confirm_delete, if (line.length > 40) line.take(39) + "…" else line, others).trim(), buildList {
            add(R.string.keep_it to {})
            if (can.canBeDeletedOnlyForSelf) add((if (chats.isSaved(chat)) R.string.delete else R.string.delete_for_me) to { delete(m, false) })
            if (can.canBeDeletedForAllUsers) add(R.string.delete_for_all to { delete(m, true) })
        })
    }

    private fun delete(m: TdApi.Message, forAll: Boolean) =
        Telegram.ask(TdApi.DeleteMessages(m.chatId, longArrayOf(m.id), forAll)) { _, error -> if (error != null) say(problem(error)) }

    private fun write() {
        box.enter()
        invalidate()
    }

    /** From the box to the messages. */
    override fun up() {
        if (index() < 0) return
        box.leave()
        requestFocus()
        invalidate()
    }

    override fun back() {
        // After opening something that was found: back to the other results first.
        if (!results.waiting || results.chatId == 0L) closeChat()
        if (results.waiting) over(results)
        invalidate()
    }

    override fun problem(text: String) = say(text)

    /** Goes to a message that was just written. */
    override fun sent(m: TdApi.Message) {
        val h = Telegram.history ?: return
        if (!h.atEnd) Telegram.jump()
        selected = m.id
        y = 0f // settle() moves it down to the last line
        wasLast = true
        changed()
    }

    private fun index() = Telegram.history?.indexOf(selected) ?: -1

    /** Keeps the right message selected when messages come and go. */
    private fun follow(h: History) {
        val list = h.messages
        if (list.isEmpty()) return
        if (selected == 0L) {
            if (Telegram.loadingHistory) return
            val read = Telegram.chats[h.chatId]?.lastReadInboxMessageId ?: 0
            val unread = list.indexOfFirst { it.id > read && !it.isOutgoing }
            select(list, if (unread >= 0) unread else list.lastIndex, below = unread < 0)
        } else {
            val at = h.indexOf(selected)
            // Gone, or it got its final number after sending: take the one that is in its place.
            if (at < 0) selected = list[(-at - 1).coerceAtMost(list.lastIndex)].id
            else if (wasLast && at < list.lastIndex && h.atEnd) select(list, list.lastIndex, below = true)
        }
        settle(list)
        fetch(h)
    }

    private fun fetch(h: History) {
        val at = h.indexOf(selected)
        if (at < 12) Telegram.older() else if (at > h.messages.size - 12) Telegram.newer()
    }

    /** False if this is the end already. */
    private fun step(by: Int): Boolean {
        val h = Telegram.history ?: return false
        val list = h.messages
        val at = index()
        if (at < 0) return false
        val tall = lay(list[at]).height
        val inch = 60 * unit
        if (by > 0 && y + tall > page + 1) y -= minOf(inch, y + tall - page)
        else if (by < 0 && y < -1) y += minOf(inch, -y)
        else if (at + by in list.indices) select(list, at + by, below = by > 0)
        else return false
        settle(list)
        h.trim(index())
        fetch(h)
        return true
    }

    /** The box or the keyboard came, went or grew: what is just above it stays just above it. */
    private fun cover(pixels: Int) {
        if (pixels == covered) return
        val moved = pixels - covered
        covered = pixels
        val at = index()
        if (at >= 0) {
            val tall = lay(messages[at]).height
            y -= moved
            if (tall <= page) y = y.coerceIn(0f, page - tall)
            settle(messages)
        }
        invalidate()
    }

    /** Selects a message and brings it on the screen, coming from above if [below]. */
    private fun select(list: List<TdApi.Message>, at: Int, below: Boolean) {
        val before = index()
        val tall = lay(list[at]).height
        if (before >= 0 && selected != 0L && kotlin.math.abs(before - at) == 1)
            y += if (at > before) lay(list[before]).height + gap else -tall - gap
        else y = if (below) page - tall else 0f
        selected = list[at].id
        y = if (tall > page) if (below) minOf(y, page - 60 * unit).coerceAtLeast(0f) else maxOf(y, 60 * unit - tall).coerceAtMost(page - tall)
        else y.coerceIn(0f, page - tall)
    }

    /** Leaves only a small gap below the last message, nor above the first one. */
    private fun settle(list: List<TdApi.Message>) {
        val at = index()
        if (at < 0) return
        wasLast = at == list.lastIndex
        var bottom = y
        var i = at
        while (i <= list.lastIndex && bottom <= page) bottom += lay(list[i++]).height + gap
        if (i > list.lastIndex && bottom - gap <= page + 1) y += page - bottom
        var above = y
        i = at
        while (i > 0 && above >= 0) above -= lay(list[--i]).height + gap
        if (i == 0 && above > gap) y -= above - gap
    }

    private fun lay(m: TdApi.Message, on: Boolean = false): Laid {
        if (!on) laid[m.id]?.let { if (it.message === m && it.content === m.content && it.info === m.interactionInfo) return it }
        val chats = Telegram.chats
        val shown = shown(m, chats)
        if (shown.kind == Kind.EVENT) {
            val layout = lines(shown.text, 13f, if (on) Color.BLACK else DIM, center = true)
            return Laid(m, m.content, m.interactionInfo, layout, null, layout.height + 6 * unit, width - 12 * unit).also { if (!on) laid[m.id] = it }
        }
        val text = SpannableStringBuilder()
        fun part(s: String, bold: Boolean, color: Int) {
            if (s.isEmpty()) return
            if (text.isNotEmpty()) text.append('\n')
            val from = text.length
            text.append(s)
            if (bold) text.setSpan(StyleSpan(Typeface.BOLD), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (!on) text.setSpan(ForegroundColorSpan(color), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val chat = chats[m.chatId]
        if (chat != null && chats.isGroup(chat) && !m.isOutgoing) {
            val who = (m.senderId as? TdApi.MessageSenderUser)?.userId ?: 0
            part(chats.name(m.senderId), true, NAMES[Math.floorMod(who, NAMES.size.toLong()).toInt()])
        }
        forwardedFrom(m, chats)?.let { part(context.getString(R.string.forwarded, it), false, DIM) }
        (m.replyTo as? TdApi.MessageReplyToMessage)?.let { part(quote(it), false, DIM) }
        part(shown.label, shown.kind != Kind.UNSHOWN, if (shown.kind == Kind.UNSHOWN) DIM else Color.WHITE)
        part(shown.text, false, Color.WHITE)
        part(reactions(m, chats), false, DIM)
        val layout = lines(text, 14f, if (on) Color.BLACK else Color.WHITE, room = WIDEST)
        val stamp = shortDate(m.date * 1000L, System.currentTimeMillis(), DateFormat.is24HourFormat(context), withTime = true)
        // Room for the longest state it can get, so that the bubble doesn't change its size.
        val states = if (m.isOutgoing) listOf(R.string.sending, R.string.not_sent).map { " " + context.getString(it) } else listOf(state(m))
        val time = (states.maxOf { textWidth(stamp + it, 11f) } + 8) * unit
        val lastLine = layout.getLineWidth(layout.lineCount - 1) + time
        val beside = lastLine <= WIDEST * unit
        val widest = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) }
        val height = layout.height + 8 * unit + if (beside) 0f else 13 * unit
        return Laid(m, m.content, m.interactionInfo, layout, stamp, height, maxOf(widest, if (beside) lastLine else time) + 14 * unit).also { if (!on) laid[m.id] = it }
    }

    private fun quote(reply: TdApi.MessageReplyToMessage): String {
        val h = Telegram.history
        val original = h?.messages?.getOrNull(h.indexOf(reply.messageId))?.takeIf { reply.chatId == h.chatId }
        val words = reply.quote?.text?.text ?: original?.let { shown(it, Telegram.chats).line } ?: return context.getString(R.string.reply_older)
        val who = original?.let { Telegram.chats.name(it.senderId) + ": " }.orEmpty()
        return "> $who" + words.replace('\n', ' ').let { if (it.length > 40) it.take(39) + "…" else it }
    }

    private fun state(m: TdApi.Message): String = when {
        m.sendingState is TdApi.MessageSendingStatePending -> " " + context.getString(R.string.sending)
        m.sendingState != null -> " " + context.getString(R.string.not_sent)
        !m.isOutgoing -> if (m.editDate > 0) " " + context.getString(R.string.edited) else ""
        m.id <= (Telegram.chats[m.chatId]?.lastReadOutboxMessageId ?: 0) -> " " + context.getString(R.string.read)
        else -> " " + context.getString(R.string.sent)
    }

    private fun drawChat(canvas: Canvas, h: History) {
        val list = h.messages
        val at = index()
        if (at < 0) {
            val text = if (list.isEmpty() && h.atStart || list.isEmpty() && h.atEnd && !Telegram.loadingHistory) R.string.empty_chat else R.string.loading
            return draw(canvas, lines(context.getString(text), 15f, Color.WHITE), 6 * unit, bar + 16 * unit)
        }
        canvas.save()
        canvas.clipRect(0, bar, width, bar + page)
        val onScreen = ArrayList<Long>()
        fun one(i: Int, y: Float) {
            val tall = lay(list[i]).height
            if (y + tall > 0 && y + tall <= page + 1) onScreen += list[i].id // read when its last line can be seen
            drawMessage(canvas, list[i], bar + y, i == at && !box.active)
        }
        var down = y
        var i = at
        while (i <= list.lastIndex && down < page) {
            one(i, down)
            down += lay(list[i++]).height + gap
        }
        var up = y
        i = at
        while (i > 0 && up > 0) {
            up -= lay(list[--i]).height + gap
            one(i, up)
        }
        canvas.restore()
        onScreen.sort()
        if (hasWindowFocus() && above == null && onScreen != seen) {
            seen = onScreen
            val ids = onScreen.toLongArray()
            post { Telegram.seen(ids) }
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        seen = emptyList() // what came in meanwhile is seen from now on
        invalidate()
    }

    private fun drawMessage(canvas: Canvas, m: TdApi.Message, y: Float, on: Boolean) {
        val usual = lay(m)
        val it = if (on) lay(m, on = true) else usual
        val x = if (usual.stamp == null || !m.isOutgoing) 6 * unit else width - 6 * unit - usual.width
        if (on || usual.stamp != null) {
            fill.color = if (on) SELECTED else if (m.isOutgoing) MINE else HEADER
            fill.isAntiAlias = true
            canvas.drawRoundRect(x, y, x + usual.width, y + usual.height, 5 * unit, 5 * unit, fill)
        }
        draw(canvas, it.layout, if (usual.stamp == null) x else x + 7 * unit, y + (if (usual.stamp == null) 3 else 4) * unit)
        if (usual.stamp != null)
            drawText(canvas, usual.stamp + state(m), (x + usual.width) / unit - 6, (y + usual.height) / unit - 9, 11f, if (on) Color.BLACK else DIM, right = true)
    }

    // === SECTION: Drawing ===

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        laid.clear()
        Telegram.history?.let(::follow)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        fill.style = Paint.Style.FILL
        val trouble = connectionText()
        val h = Telegram.history
        if (h == null) {
            drawChats(canvas)
            val unread = Telegram.chats.unread()
            val right = if (trouble != 0) context.getString(trouble) else if (unread > 0) context.getString(R.string.unread, unread) else ""
            drawBars(canvas, context.getString(R.string.chats), right, if (Telegram.chats.shown().isEmpty()) 0 else R.string.ok_open)
            return
        }
        drawChat(canvas, h)
        val chat = Telegram.chats[h.chatId]
        val right = when {
            trouble != 0 -> context.getString(trouble)
            chat == null -> ""
            chat.unreadCount > 0 -> context.getString(R.string.unread, chat.unreadCount)
            Telegram.chats.isGroup(chat) -> Telegram.chats.memberCount(chat).let { resources.getQuantityString(R.plurals.members, it, it) }
            Telegram.chats.isOnline(chat, System.currentTimeMillis()) -> context.getString(R.string.online)
            else -> ""
        }
        if (status != 0) {
            val words = lines(context.getString(status), 14f, Color.WHITE)
            val y = bar + page - words.height - 8 * unit
            fill.color = Color.BLACK
            canvas.drawRect(0f, y, width.toFloat(), (bar + page).toFloat(), fill)
            draw(canvas, words, 6 * unit, y + 4 * unit)
        }
        val m = messages.getOrNull(index())
        val canWrite = chat != null && Telegram.chats.canWrite(chat)
        val hint = when {
            box.active -> R.string.ok_send
            failed(m) != null -> R.string.ok_again
            m != null && shown(m, Telegram.chats).kind != Kind.EVENT -> when (shown(m, Telegram.chats).kind) {
                Kind.PHOTO -> R.string.ok_photo
                Kind.VOICE -> R.string.ok_voice
                else -> if (canWrite) R.string.ok_sheet else R.string.ok_react
            }
            else -> if (canWrite) R.string.ok_write else 0
        }
        drawBars(canvas, chat?.let(Telegram.chats::name).orEmpty(), right, hint)
    }
}
