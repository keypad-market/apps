package io.github.djmcc34.mailslot

import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.text.InputType
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import java.io.IOException
import kotlin.concurrent.thread

private const val SAVE_AFTER = 1000L

/** The screen for writing. It saves by itself, a second after the last key and when it is left. */
class ComposeForm(
    context: Context, private val accounts: Accounts, private val outbox: Outbox, private val pick: () -> Unit,
    private val close: (sending: Draft?) -> Unit,
) : Form(context) {
    private var draft: Draft? = null
    private var untouched = true
    private var filling = false
    private val sentences = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    private val to = field(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, R.string.ok_next)
    private val subject = field(sentences or InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT, R.string.ok_next)
    private val body = field(sentences or InputType.TYPE_TEXT_FLAG_MULTI_LINE, R.string.menu_send)
    private val quote = label(14f, DIM)
    private val files = LinearLayout(context).apply { orientation = VERTICAL }
    private var adding = false

    /** The draft that waits while another app is open to choose a file. Android may close this app meanwhile. */
    var picking: Long? = null
        private set
    private val saver = Runnable { save() }

    init {
        val gap = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(3f) }
        content.addView(row(R.string.to_label, to), gap)
        content.addView(row(R.string.subject_label, subject), gap)
        content.addView(files)
        content.addView(status)
        body.gravity = Gravity.TOP
        content.addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 1f))
        quote.maxLines = 8
        content.addView(quote)
        onOk(to) { edit(subject) }
        onOk(subject) { edit(body) }
        onOk(body) { body.text.replace(body.selectionStart.coerceAtLeast(0), body.selectionEnd.coerceAtLeast(0), "\n") }
        body.setOnEditorActionListener(null) // Enter from the keyboard is a new line as usual
        for (f in listOf(to, subject, body)) f.onChange {
            if (!filling) {
                untouched = false
                status.visibility = View.GONE
                removeCallbacks(saver)
                postDelayed(saver, SAVE_AFTER)
            }
        }
    }

    private fun row(name: Int, field: View) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(label(13f, DIM).apply { setText(name) }, LayoutParams(px(48f), LayoutParams.WRAP_CONTENT))
        addView(field, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
    }

    fun open(d: Draft) {
        draft = d
        untouched = true
        filling = true
        to.setText(d.to)
        subject.setText(d.subject)
        body.setText(d.body)
        filling = false
        showQuote(d.quote)
        showFiles()
        title.setText(if (d.isReply) R.string.reply else R.string.write)
        corner.text = ""
        status.visibility = View.GONE
        edit(if (d.to.isEmpty()) to else if (d.subject.isEmpty() && !d.isReply) subject else body)
    }

    private fun showQuote(text: String) {
        quote.text = text
        quote.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Also called when the app goes to the background. */
    fun save() {
        removeCallbacks(saver)
        val old = draft ?: return
        if (untouched) return
        val typed = old.copy(to = to.text.toString().trim(), subject = subject.text.toString(), body = body.text.toString())
        val d = if (typed != old) changed(typed) else old
        draft = d
        if (d.to.isEmpty() && d.subject.isBlank() && d.body.isBlank() && d.quote.isEmpty() && picking == null && outbox.drafts.files(d.id).isEmpty())
            return outbox.drafts.remove(d.id)
        outbox.drafts.save(d)
        corner.text = context.getString(R.string.saved, DateFormat.getTimeFormat(context).format(d.changed))
    }

    /** A changed message is a new one. With the old number, mail services might drop it as a double. */
    private fun changed(d: Draft): Draft {
        untouched = false
        val id = if (d.state == State.MAYBE) newMessageId(accounts.current?.address.orEmpty()) else d.messageId
        return d.copy(messageId = id, state = State.DRAFT, changed = System.currentTimeMillis())
    }

    private fun showFiles() {
        files.removeAllViews()
        for (f in outbox.drafts.files(draft?.id ?: return)) files.addView(
            button(context.getString(R.string.file, f.name) + ", " + sizeText(f.length()), R.string.ok_take_out) {
                confirmNo(context, context.getString(R.string.confirm_take_out, f.name)) {
                    f.delete()
                    filesChanged()
                    edit(body)
                }
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(3f) })
    }

    private fun filesChanged() {
        draft = changed(draft ?: return)
        save()
        showFiles()
    }

    private fun askFile() {
        if (adding) return
        val d = draft ?: return
        untouched = false
        draft = d.copy(changed = System.currentTimeMillis())
        picking = d.id
        save()
        hideKeyboard()
        pick()
    }

    /** The other app is closed, with a file or without. */
    fun picked(uri: Uri?) {
        picking = null
        val d = draft ?: return
        untouched = false
        edit(body)
        if (uri == null) return
        adding = true
        say(R.string.adding)
        val room = MAX_FILES - outbox.drafts.files(d.id).sumOf { it.length() }
        thread {
            val (file, problem) = try {
                takeFile(context, uri, room).let { it to if (keepsPlace(it.first, it.second)) R.string.keeps_place else 0 }
            } catch (_: TooBigException) {
                null to R.string.too_big
            } catch (_: Exception) { // whatever the other app does wrong
                null to R.string.not_added
            }
            post {
                adding = false
                if (draft?.id != d.id) file?.first?.delete() else if (file == null) say(problem) else try {
                    outbox.drafts.addFile(d.id, file.first, file.second)
                    if (problem == 0) status.visibility = View.GONE else say(problem)
                    filesChanged()
                } catch (_: IOException) {
                    say(R.string.not_added)
                }
            }
        }
    }

    override fun leave() {
        save()
        finish(null)
    }

    private fun finish(sending: Draft?) {
        draft = null
        hideKeyboard()
        close(sending)
    }

    private fun askSend() {
        if (adding) return say(R.string.adding)
        save()
        val d = draft ?: return
        val files = outbox.drafts.files(d.id)
        val account = accounts.all.firstOrNull { it.id == d.account } ?: return
        val recipients = addresses(d.to) ?: return say(R.string.check_address).also { edit(to) }
        if (d.body.isBlank() && d.quote.isEmpty() && files.isEmpty()) return say(R.string.empty_message).also { edit(body) }
        val again = if (d.state == State.MAYBE) context.getString(R.string.may_be_double) + "\n\n" else ""
        val with = files.joinToString("") { "\n" + context.getString(R.string.file, it.name) + ", " + sizeText(it.length()) }
        AlertDialog.Builder(context)
            .setMessage(again + context.getString(R.string.confirm_send, recipients.joinToString("\n"),
                d.subject.ifBlank { context.getString(R.string.no_subject) }, account.address) + if (with.isEmpty()) "" else "\n$with")
            .setPositiveButton(R.string.send) { _, _ ->
                outbox.drafts.save(d) // also when nothing was typed since it was opened
                finish(d)
            }
            .setNegativeButton(R.string.not_yet, null)
            .show()
            .getButton(if (d.state == State.MAYBE) AlertDialog.BUTTON_NEGATIVE else AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    override fun showMenu() = choose(buildList {
        add(R.string.send to ::askSend)
        add(R.string.attach to ::askFile)
        add(R.string.save_close to ::leave)
        if (!draft?.quote.isNullOrEmpty()) add(R.string.drop_quote to {
            draft = draft?.let { changed(it.copy(quote = "")) }
            showQuote("")
            save()
        })
        add(R.string.delete_draft to ::askDelete)
        add(R.string.help to { showText(context, context.getString(R.string.write_help)) })
    })

    private fun askDelete() {
        val d = draft ?: return
        confirmNo(context, context.getString(R.string.confirm_delete_draft)) {
            removeCallbacks(saver)
            outbox.drafts.remove(d.id)
            finish(null)
        }
    }
}
