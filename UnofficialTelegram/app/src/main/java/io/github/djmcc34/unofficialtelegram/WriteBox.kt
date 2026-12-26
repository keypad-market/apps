package io.github.djmcc34.unofficialtelegram

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.drinkless.tdlib.TdApi

private const val TYPING_EVERY = 5000L // Telegram shows "typing" for about 6 seconds
private const val FOOT = 23f

/**
 * The box for writing, below the messages of a chat. It grows with its text and stays above the keyboard.
 * Unsent text stays with its chat, as a draft that the owner's other devices see too.
 */
class WriteBox(context: Context, private val keys: Keys) : LinearLayout(context) {
    interface Keys {
        fun sent(m: TdApi.Message)
        fun up()
        fun back()
        fun menu()
        fun problem(text: String)
    }

    private val quote = TextView(context)
    private val field = EditText(context)
    private val frame = GradientDrawable()
    private var chatId = 0L
    private var reply: TdApi.InputMessageReplyToMessage? = null
    private var kept = plain("") // what the draft holds
    private var keptReply: TdApi.InputMessageReplyToMessage? = null
    private var filling = false
    private var busy = false
    private var backDown = false
    private var typingAt = 0L

    /** True while keys go to this box, false while they go to the messages. */
    var active = false
        private set
    val isEmpty get() = field.text.isBlank()
    val isReply get() = reply != null

    init {
        orientation = VERTICAL
        visibility = GONE
        setBackgroundColor(BACKGROUND)
        setPadding(px(3f), px(2f), px(3f), px(2f))
        layoutParams = FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { bottomMargin = px(FOOT) }
        quote.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(13f).toFloat())
            setTextColor(DIM)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(px(4f), 0, px(4f), px(2f))
        }
        field.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(16f).toFloat())
            setTextColor(Color.WHITE)
            setHintTextColor(DIM)
            setHint(R.string.message)
            setPadding(px(5f), px(3f), px(5f), px(3f))
            background = frame
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            maxLines = 4
            setOnKeyListener { _, keyCode, event -> key(keyCode, event) }
            setOnEditorActionListener { _, _, event ->
                if (event == null) send()
                true
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) {
                    if (!filling) typing()
                }
            })
        }
        addView(quote)
        addView(field)
        look()
        setOnApplyWindowInsetsListener { _, insets ->
            val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
            // The keyboard lies just above the bottom bar, and draws 8 pixels more than it says.
            val below = if (keyboard == 0) px(FOOT) else maxOf(px(FOOT), keyboard + px(10f))
            val at = layoutParams as FrameLayout.LayoutParams
            if (at.bottomMargin != below) {
                at.bottomMargin = below
                layoutParams = at
            }
            insets
        }
    }

    private fun px(size: Float) = (size * resources.displayMetrics.heightPixels / 320f + 0.5f).toInt()
    private fun plain(s: String) = TdApi.FormattedText(s, emptyArray())
    private fun keyboard() = context.getSystemService(InputMethodManager::class.java)

    private fun look() {
        frame.setColor(FIELD)
        frame.setStroke(px(if (active) 2f else 1f), if (active) SELECTED else HEADER)
    }

    // === SECTION: Opening and leaving ===

    fun open(chat: TdApi.Chat) {
        chatId = chat.id
        busy = false
        typingAt = 0
        kept = (chat.draftMessage?.content as? TdApi.DraftMessageContentText)?.text ?: plain("")
        keptReply = chat.draftMessage?.replyTo as? TdApi.InputMessageReplyToMessage
        reply = keptReply
        fill(kept.text)
        showQuote(null)
        val mine = reply
        if (mine != null) Telegram.ask(TdApi.GetMessage(chatId, mine.messageId)) { found, _ -> if (reply === mine) showQuote(found) }
        visibility = VISIBLE
    }

    /** Keeps the unsent text and puts the box away. */
    fun close() {
        if (chatId == 0L) return
        save()
        if (typingAt != 0L) Telegram.ask(TdApi.SendChatAction(chatId, null, "", null))
        chatId = 0
        reply = null
        leave()
        fill("")
        visibility = GONE
    }

    /** The keys go to this box from now on. */
    fun enter() {
        if (chatId == 0L) return
        active = true
        look()
        field.requestFocus()
        field.post { if (active) keyboard().showSoftInput(field, 0) }
    }

    /** The keys go to the messages; the text stays. */
    fun leave() {
        active = false
        look()
        keyboard().hideSoftInputFromWindow(windowToken, 0)
    }

    private fun fill(text: String) {
        filling = true
        field.setText(text)
        field.setSelection(field.text.length)
        filling = false
    }

    /** Also called when the app leaves the screen. */
    fun save() {
        if (chatId == 0L || busy) return
        val typed = field.text.toString()
        if (typed == kept.text && (reply?.messageId == keptReply?.messageId || typed.isBlank())) return
        if (typed != kept.text) kept = plain(typed)
        keptReply = reply
        val draft = if (typed.isBlank()) null
        else TdApi.DraftMessage(reply, (System.currentTimeMillis() / 1000).toInt(), TdApi.DraftMessageContentText(kept, null), 0, null)
        Telegram.ask(TdApi.SetChatDraftMessage(chatId, null, draft))
    }

    // === SECTION: Writing ===

    /** Makes the text an answer to [to], or to nothing. */
    fun replyTo(to: TdApi.Message?) {
        reply = to?.let { TdApi.InputMessageReplyToMessage(it.id, null, 0, "") }
        showQuote(to)
    }

    private fun showQuote(to: TdApi.Message?) {
        quote.visibility = if (reply == null) View.GONE else View.VISIBLE
        quote.text = if (to == null) context.getString(R.string.reply_to_older)
        else context.getString(R.string.reply_to, Telegram.chats.name(to.senderId), shown(to, Telegram.chats).line.take(60))
    }

    /** Others see "typing" only while something is really being typed. */
    private fun typing() {
        val now = SystemClock.elapsedRealtime()
        if (field.text.isBlank() || typingAt != 0L && now - typingAt < TYPING_EVERY) return
        typingAt = now
        Telegram.ask(TdApi.SendChatAction(chatId, null, "", TdApi.ChatActionTyping()))
    }

    fun newLine() {
        field.text.replace(field.selectionStart.coerceAtLeast(0), field.selectionEnd.coerceAtLeast(0), "\n")
    }

    fun send() {
        val typed = field.text.toString()
        if (busy || chatId == 0L || typed.isBlank()) return
        busy = true
        // A draft from another device can have bold text or links; unchanged, it is sent with them.
        val words = if (typed == kept.text) kept else plain(typed)
        val chat = chatId
        Telegram.ask(TdApi.SendMessage(chat, null, reply, null, null, TdApi.InputMessageText(words, null, true))) { sent, error ->
            if (chatId != chat) return@ask
            busy = false
            if (error != null || sent == null) return@ask keys.problem(problem(error ?: return@ask))
            kept = plain("")
            keptReply = null
            typingAt = 0
            replyTo(null)
            if (field.text.toString() == typed) fill("")
            keys.sent(sent)
        }
    }

    private fun key(code: Int, event: KeyEvent): Boolean {
        val first = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) send()
            KeyEvent.KEYCODE_DPAD_UP -> {
                val line = field.layout?.getLineForOffset(field.selectionStart.coerceAtLeast(0)) ?: 0
                if (!first || line > 0) return false
                keys.up()
            }
            else -> return false
        }
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val first = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        when (event.keyCode) {
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) keys.menu()
            // The keyboard erases with Back. Holding it until the box is empty must not close the chat too.
            KeyEvent.KEYCODE_BACK -> if (first) backDown = true else if (event.action == KeyEvent.ACTION_UP) {
                if (backDown && !event.isCanceled) if (reply != null) replyTo(null) else keys.back()
                backDown = false
            }
            else -> return super.dispatchKeyEvent(event)
        }
        return true
    }
}
