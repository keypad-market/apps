package io.github.djmcc34.mailslot

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.View
import java.io.IOException

val BACKGROUND = Color.parseColor("#101820")
val HEADER = Color.parseColor("#2C3A47")
val SELECTED = Color.parseColor("#FFD600")
val DIM = Color.parseColor("#A9B6C2")
val FIELD = Color.parseColor("#1B2732")
private const val ROWS = 6
private const val PDF = "application/pdf"

val Problem.text
    get() = when (this) {
        Problem.SIGN_IN -> R.string.problem_sign_in
        Problem.NO_INTERNET -> R.string.problem_no_internet
        Problem.SLOW -> R.string.problem_slow
        Problem.UNSAFE -> R.string.problem_unsafe
        Problem.GONE -> R.string.problem_gone
        Problem.LOST -> R.string.problem_lost
        Problem.NOT_SAVED -> R.string.problem_not_saved
        Problem.OTHER -> R.string.problem_other
    }

private val Box.title
    get() = when (this) {
        Box.INBOX -> R.string.inbox
        Box.DRAFTS -> R.string.drafts
        Box.SENT -> R.string.sent
        Box.TRASH -> R.string.trash
    }

fun showText(context: Context, text: CharSequence) {
    AlertDialog.Builder(context)
        .setMessage(text)
        .setPositiveButton(R.string.ok, null)
        .show()
        .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
}

/** Asks, with "No" chosen beforehand. */
fun confirmNo(context: Context, text: String, action: () -> Unit) {
    AlertDialog.Builder(context)
        .setMessage(text)
        .setPositiveButton(R.string.yes) { _, _ -> action() }
        .setNegativeButton(R.string.no, null)
        .show()
        .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
}

/** The list of messages and the message itself. */
class MainView(
    context: Context, private val accounts: Accounts, private val worker: Worker, private val outbox: Outbox,
    private val check: Check, private val addAccount: (Service, String?) -> Unit, private val compose: (Draft) -> Unit,
    private val askWords: (folder: String) -> Unit, private val showPdf: (Uri, String) -> Unit,
) : View(context) {
    /** A block of the open message, laid out. [y] counts from the top of the message. */
    private class Item(val block: Block?, val layouts: List<StaticLayout>, val y: Int, val height: Int) {
        val canFocus get() = block is Link || block is FileInfo
    }

    private val cache = Cache(context.filesDir.resolve("mail"))
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint()
    private val downloads = HashMap<String, Uri>() // since the app was started, so that opening a file again doesn't load it again
    private val fakeServer = resources.getBoolean(R.bool.fake_server)

    private var box = Box.INBOX
    private var listing = Listing()
    private var words: String? = null // the list holds what was found with these
    private var inText = false
    private var selected = 0
    private var top = 0
    private var status: String? = null
    private var busy = false

    private var opened: Header? = null
    private var items: List<Item> = emptyList()
    private var blocks: List<Block>? = null
    private var loaded = false
    private var scroll = 0
    private var focus = -1

    private val unit get() = height / 320f
    private val bar get() = (26 * unit).toInt()
    private val foot get() = (23 * unit).toInt()
    private val page get() = height - bar - foot

    init {
        isFocusable = true
        accountChanged(refresh = false)
    }

    // === SECTION: Mail ===

    fun accountChanged(refresh: Boolean) {
        box = Box.INBOX
        showBox(refresh)
    }

    private fun showBox(refresh: Boolean) {
        worker.cancel()
        opened = null
        words = null
        busy = false
        status = null
        selected = 0
        top = 0
        if (box == Box.INBOX) accounts.current?.let(check::clearNotice)
        listing = accounts.current?.let { if (box == Box.DRAFTS) draftList(it) else cache.list(it, box) } ?: Listing()
        if (refresh) refresh() else if (box != Box.DRAFTS) remindOfUnsent()
        invalidate()
    }

    /** The app is on the screen again. The timed check may have saved new mail meanwhile. */
    fun shown() {
        val account = accounts.current ?: return
        if (box != Box.INBOX) return
        check.clearNotice(account)
        if (words != null) return
        val fresh = cache.list(account, box)
        val h = opened
        if (h == null) showList(fresh) else {
            val at = fresh.headers.indexOfFirst { it.uid == h.uid }
            if (at < 0) return
            listing = fresh
            selected = at
        }
        invalidate()
    }

    private fun draftList(a: Account) = Listing(1, outbox.drafts.of(a).map {
        Header(it.id, "", "", it.to, it.subject.ifBlank { oneLine(it.body.take(100)) }, it.changed, seen = it.state == State.DRAFT,
            files = outbox.drafts.files(it.id).isNotEmpty())
    })

    /** A message that didn't go out must not be forgotten. */
    private fun remindOfUnsent() {
        val count = outbox.drafts.all().count { it.state == State.MAYBE || it.state == State.FAILED }
        if (count > 0) status = resources.getQuantityString(R.plurals.unsent, count, count)
    }

    private fun refresh() {
        val account = accounts.current ?: return
        if (box == Box.DRAFTS) return showBox(refresh = false)
        words?.let { return search(it, inText) }
        val (box, known) = box to listing
        work(R.string.getting_mail, { s -> s.refresh(box, known).also { if (!s.cancelled) cache.save(account, box, it) } }) { showList(it) }
    }

    private fun older() {
        val account = accounts.current ?: return
        val (box, known) = box to listing
        words?.let { w ->
            val text = inText
            return work(R.string.searching, { it.search(box, w, text, known) }) { showList(it) }
        }
        work(R.string.getting_older, { s -> s.older(box, known).also { if (!s.cancelled) cache.save(account, box, it) } }) { showList(it) }
    }

    fun search(what: String, text: Boolean = false) {
        val box = box
        work(R.string.searching, { it.search(box, what, text) }) {
            words = what
            inText = text
            listing = it
            selected = 0
            top = 0
        }
    }

    /** Keeps the same message selected when new ones come in above it, except at the top. */
    private fun showList(l: Listing) {
        val uid = listing.headers.getOrNull(selected)?.uid
        val wasOlder = selected == listing.headers.size && selected > 0
        listing = l
        if (selected > 0 && !wasOlder) selected = l.headers.indexOfFirst { it.uid == uid }
        selected = selected.coerceIn(0, maxOf(0, rows() - 1))
    }

    private fun <T : Any> work(what: Int, job: (Server) -> T, done: (T) -> Unit) {
        val account = accounts.current ?: return
        busy = true
        status = context.getString(what)
        invalidate()
        worker.run(account, accounts.password(account), job) { result, error ->
            busy = false
            status = error?.let {
                val problem = problem(it)
                // Only where # does the same thing again.
                val retry = what in listOf(R.string.getting_mail, R.string.getting_message) + listOfNotNull(R.string.searching.takeIf { words != null }) &&
                    problem in listOf(Problem.NO_INTERNET, Problem.SLOW, Problem.LOST, Problem.OTHER)
                context.getString(problem.text) + if (retry) " " + context.getString(R.string.tries_again) else ""
            }
            if (result != null) done(result)
            invalidate()
        }
    }

    private fun open(index: Int) {
        if (busy && opened != null && loaded) return // a slip of the finger must not stop a download
        val account = accounts.current ?: return
        val header = listing.headers.getOrNull(index) ?: return
        if (box == Box.DRAFTS) return openDraft(header.uid)
        worker.cancel()
        busy = false
        status = null
        selected = index
        opened = header
        loaded = false
        val (box, known) = box to listing
        val saved = cache.body(account, box, header.uid)
        show(header, saved)
        if (saved == null) work(R.string.getting_message, { s ->
            s.open(box, known, header.uid).also { if (!s.cancelled) cache.saveBody(account, box, header, it) }
        }) {
            show(header, it)
            seen(account, header)
        } else if (!header.seen) {
            // It was read here before, and marked as unread elsewhere.
            worker.run(account, accounts.password(account), { it.markSeen(box, known, header.uid) }) { _, error ->
                if (error == null) seen(account, header)
            }
        }
        invalidate()
    }

    private fun seen(account: Account, header: Header) {
        if (header.seen) return
        fun Listing.changed() = copy(headers = headers.map { if (it.uid == header.uid) it.copy(seen = true) else it })
        listing = listing.changed()
        // The list on the screen may be what a search found.
        cache.save(account, box, cache.list(account, box).changed())
    }

    private fun askFile(file: FileInfo) {
        if (busy) return
        val canOpen = canOpen(file.name)
        AlertDialog.Builder(context).apply {
            setMessage(context.getString(R.string.confirm_download, file.name, sizeText(file.size)) +
                if (canOpen) "" else "\n\n" + context.getString(R.string.no_app))
            if (canOpen) setPositiveButton(R.string.open) { _, _ -> download(file, thenOpen = true) }
            setNeutralButton(R.string.download) { _, _ -> download(file, thenOpen = false) }
            setNegativeButton(R.string.cancel, null)
        }.show().getButton(if (canOpen) AlertDialog.BUTTON_POSITIVE else AlertDialog.BUTTON_NEUTRAL).requestFocus()
    }

    private fun download(file: FileInfo, thenOpen: Boolean) {
        val h = opened ?: return
        val (box, known) = box to listing
        val key = "${accounts.current?.id} $box ${known.validity} ${h.uid} ${file.path}"
        val before = downloads[key]?.takeIf(::stillThere)
        if (thenOpen && before != null) return openFile(before, file.name)
        work(R.string.downloading, { s ->
            saveDownload(context, file.name) { out ->
                s.download(box, known, h.uid, file.path, out) { done ->
                    post {
                        if (busy && !s.cancelled) status = context.getString(R.string.downloaded_part, sizeText(done), sizeText(maxOf(done, file.size)))
                        invalidate()
                    }
                }
            }
        }) { uri ->
            downloads[key] = uri
            status = context.getString(R.string.downloaded, file.name)
            if (thenOpen) openFile(uri, file.name)
        }
    }

    private fun stillThere(uri: Uri) = try {
        context.contentResolver.openFileDescriptor(uri, "r")?.close() != null
    } catch (_: IOException) {
        false
    }

    private fun canOpen(name: String): Boolean {
        val type = typeOf(name)
        // This app may not install other apps, so Android would close its installer without a word.
        return type == PDF || type != "application/vnd.android.package-archive" &&
            Intent(Intent.ACTION_VIEW).setDataAndType(MediaStore.Downloads.EXTERNAL_CONTENT_URI, type).resolveActivity(context.packageManager) != null
    }

    private fun openFile(uri: Uri, name: String) {
        val type = typeOf(name)
        if (type == PDF) showPdf(uri, name) else try {
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: ActivityNotFoundException) {
            showText(context, context.getString(R.string.no_app))
        }
    }

    // === SECTION: Writing and deleting ===

    private fun write(to: String = "") {
        val account = accounts.current ?: return
        compose(Draft(outbox.drafts.newId(), account.id, to, messageId = newMessageId(account.address)))
    }

    private fun reply() {
        val account = accounts.current ?: return
        val h = opened ?: return
        val blocks = blocks ?: return
        val origin = blocks.filterIsInstance<Origin>().firstOrNull()
        val quote = quote(h.from.ifEmpty { h.address }, longDate(h.date, DateFormat.is24HourFormat(context)), blocks)
        compose(Draft(outbox.drafts.newId(), account.id, origin?.replyTo.orEmpty().ifEmpty { h.address }, replySubject(h.subject), "", quote,
            origin?.id.orEmpty(), origin?.references.orEmpty(), newMessageId(account.address)))
    }

    private fun openDraft(id: Long) {
        val d = outbox.drafts.get(id) ?: return showBox(refresh = false)
        when (d.state) {
            State.DRAFT, State.FAILED -> compose(d)
            State.SENDING -> status = context.getString(R.string.still_sending)
            State.MAYBE -> choose(context.getString(R.string.maybe_title), listOf(
                context.getString(R.string.look_in_sent) to { lookInSent(d) },
                context.getString(R.string.open_again) to { compose(d) },
                context.getString(R.string.delete) to { askDelete() },
            ))
        }
    }

    private fun lookInSent(d: Draft) = work(R.string.looking_in_sent, { it.wasSent(d.messageId) }) { found ->
        if (found) {
            outbox.drafts.remove(d.id)
            showBox(refresh = false)
        }
        showText(context, context.getString(if (found) R.string.was_sent else R.string.not_in_sent))
    }

    /** The writing screen was closed, with a message to send or without. */
    fun written(d: Draft?) {
        val account = accounts.all.firstOrNull { it.id == d?.account }
        val password = account?.let { accounts.password(it) }
        if (d != null && account != null) {
            if (password == null) status = context.getString(R.string.problem_sign_in) else {
                val files = outbox.drafts.files(d.id).isNotEmpty()
                outbox.send(account, password, d)
                status = context.getString(if (files) R.string.sending_files else R.string.sending)
                keepScreenOn = files // when the phone falls asleep, a long upload may stop
            }
        }
        if (box == Box.DRAFTS) listing = draftList(accounts.current ?: return)
        selected = selected.coerceIn(0, maxOf(0, rows() - 1))
        invalidate()
    }

    /** How sending ended. */
    fun sent(d: Draft, error: SendException?) {
        keepScreenOn = false
        if (box == Box.DRAFTS) accounts.current?.let { listing = draftList(it) }
        selected = selected.coerceIn(0, maxOf(0, rows() - 1))
        if (!busy) status = if (error == null) context.getString(R.string.was_sent_short) else null
        invalidate()
        if (error == null) return
        val name = d.subject.ifBlank { context.getString(R.string.no_subject) }
        val why = error.refusal ?: context.getString(problem(error).text)
        showText(context, if (afterFailure(d, error).state == State.MAYBE) context.getString(R.string.maybe_sent, name) else context.getString(R.string.not_sent, name, why))
    }

    private fun askDelete() {
        val account = accounts.current ?: return
        val h = listing.headers.getOrNull(selected) ?: return
        val (box, known) = box to listing
        if (box == Box.TRASH) {
            status = context.getString(R.string.in_trash_already)
            return
        }
        val name = h.subject.ifEmpty { context.getString(R.string.no_subject) }.let { if (it.length > 60) it.take(60) + "…" else it }
        if (box == Box.DRAFTS) {
            if (outbox.drafts.get(h.uid)?.state == State.SENDING) status = context.getString(R.string.still_sending)
            else confirmNo(context, context.getString(R.string.confirm_delete_draft)) {
                outbox.drafts.remove(h.uid)
                written(null)
            }
            return
        }
        confirmNo(context, context.getString(R.string.confirm_delete, name)) {
            opened = null
            work(R.string.deleting, { s ->
                s.moveToTrash(box, known, h.uid)
                fun Listing.left() = copy(headers = headers.filter { it.uid != h.uid })
                if (!s.cancelled) cache.save(account, box, cache.list(account, box).left())
                known.left()
            }) {
                listing = it
                selected = selected.coerceIn(0, maxOf(0, rows() - 1))
                status = context.getString(R.string.moved_to_trash)
            }
        }
    }

    // === SECTION: Keys ===

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        if (!busy) status = null
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> if (opened != null) scrollBy(-1) else step(-1, first)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> if (opened != null) scrollBy(1) else step(1, first)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> if (opened == null) pageBy(-1) else if (first && selected > 0) open(selected - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 ->
                if (opened == null) pageBy(1) else if (first && selected < listing.headers.lastIndex) open(selected + 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> if (first) ok()
            KeyEvent.KEYCODE_POUND -> if (first && !busy) if (opened == null) refresh() else if (loaded) reply() else open(selected)
            KeyEvent.KEYCODE_STAR -> if (first && !busy) askDelete()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            KeyEvent.KEYCODE_BACK -> if (first) back()
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    private fun back() {
        val working = busy
        worker.cancel()
        busy = false
        status = null
        when {
            working && (opened == null || loaded) -> Unit // Back only stops the refresh or the download
            opened != null -> opened = null
            words != null -> showBox(false)
            box != Box.INBOX -> {
                box = Box.INBOX
                showBox(false)
            }
            else -> (context as Activity).finish()
        }
    }

    private fun ok() {
        if (opened == null) return when {
            accounts.current == null -> chooseService()
            selected < listing.headers.size -> open(selected)
            busy -> Unit
            listing.headers.isEmpty() -> words.let { if (it != null && !inText) search(it, true) else refresh() }
            else -> older()
        }
        when (val block = items.getOrNull(focus)?.block) {
            is Link -> askLink(block)
            is FileInfo -> askFile(block)
            else -> scrollTo(scroll + page * 4 / 5)
        }
    }

    /** The messages, and "Load older" as the last row. */
    private fun rows() = listing.headers.size + if (listing.more) 1 else 0

    private fun step(by: Int, wrap: Boolean) {
        val count = rows()
        if (count == 0) return
        // Holding the key stops at the end instead of going round.
        selected = if (wrap) Math.floorMod(selected + by, count) else (selected + by).coerceIn(0, count - 1)
    }

    private fun pageBy(by: Int) {
        selected = (selected + by * (ROWS - 1)).coerceIn(0, maxOf(0, rows() - 1))
    }

    private fun lastScroll() = maxOf(0, (items.lastOrNull()?.let { it.y + it.height } ?: 0) - page)

    private fun scrollTo(y: Int) {
        scroll = y.coerceIn(0, lastScroll())
        val item = items.getOrNull(focus) ?: return
        if (item.y + item.height <= scroll || item.y >= scroll + page) focus = -1
    }

    /** Goes to the next link or file if it is on the screen already, else moves the text. */
    private fun scrollBy(by: Int) {
        val visible = items.indices.filter { items[it].canFocus && items[it].y < scroll + page && items[it].y + items[it].height > scroll }
        val next = if (by > 0) visible.firstOrNull { it > focus } else visible.lastOrNull { focus < 0 || it < focus }
        val before = scroll
        if (next == null) scrollTo(scroll + (by * 60 * unit).toInt()) else {
            focus = next
            val item = items[next]
            if (item.y < scroll) scrollTo(item.y) else if (item.y + item.height > scroll + page) scrollTo(item.y + item.height - page)
        }
        if (next == null && scroll == before && by < 0) focus = -1
    }

    // === SECTION: Menus ===

    private fun showMenu() {
        val actions = buildList<Pair<Int, () -> Unit>> {
            if (accounts.current != null) {
                if (opened != null && loaded) add(R.string.reply to ::reply)
                add(R.string.write to { write() })
                if (!busy && box != Box.TRASH && selected < listing.headers.size) add(R.string.delete to ::askDelete)
                if (opened == null && box != Box.DRAFTS) add(R.string.search to { askWords(context.getString(box.title)) })
                words?.let { w -> if (opened == null && !inText) add(R.string.search_text to { search(w, true) }) }
                if (opened == null) add(R.string.refresh to ::refresh)
                add(R.string.folders to ::showFolders)
            }
            add(R.string.accounts to ::showAccounts)
            add(R.string.settings to ::showSettings)
            add(R.string.help to { showText(context, context.getString(R.string.help_text)) })
        }
        choose(null, actions.map { context.getString(it.first) to it.second })
    }

    private fun choose(title: String?, actions: List<Pair<String, () -> Unit>>, checked: Int = -1) {
        val names = actions.map { it.first }.toTypedArray()
        AlertDialog.Builder(context).setTitle(title).apply {
            if (checked < 0) setItems(names) { _, i -> actions[i].second() }
            else setSingleChoiceItems(names, checked) { dialog, i ->
                dialog.dismiss()
                actions[i].second()
            }
        }.show()
    }

    private fun showFolders() = choose(null, Box.entries.map { b ->
        context.getString(b.title) to {
            box = b
            showBox(refresh = false)
        }
    }, box.ordinal)

    private fun showAccounts() {
        val current = accounts.current ?: return chooseService()
        choose(null, buildList {
            for (a in accounts.all) add(a.address to {
                accounts.current = a
                accountChanged(refresh = false)
            })
            add(context.getString(R.string.add) to ::chooseService)
            add(context.getString(R.string.change_password) to { addAccount(current.service, current.address) })
            add(context.getString(R.string.remove) to { askRemove(current) })
        }, accounts.all.indexOf(current))
    }

    private val intervals = listOf(0 to R.string.check_off, 30 to R.string.check_30, 60 to R.string.check_60)

    private fun showSettings() {
        val now = context.getString(intervals.first { it.first == check.every }.second)
        val drafts = outbox.drafts.all().sumOf { d -> outbox.drafts.files(d.id).sumOf { it.length() } }
        val mail = sizeText(cache.used())
        choose(if (drafts == 0L) context.getString(R.string.space_used, mail) else context.getString(R.string.space_both, mail, sizeText(drafts)), listOf(
            context.getString(R.string.check_setting, now) to ::chooseCheck,
            context.getString(R.string.clear_cache) to {
                confirmNo(context, context.getString(R.string.confirm_clear)) {
                    worker.cancel()
                    cache.clear()
                    showBox(refresh = false)
                }
            },
        ))
    }

    private fun chooseCheck() = choose(context.getString(R.string.check_title), intervals.map { (minutes, name) ->
        context.getString(name) to {
            check.every = minutes
            if (minutes > 0) {
                if (Build.VERSION.SDK_INT >= 33) (context as Activity).requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
                showText(context, context.getString(R.string.check_on))
            }
        }
    }, intervals.indexOfFirst { it.first == check.every })

    private fun chooseService() = choose(context.getString(R.string.which_service), Service.entries.filter { it != Service.FAKE || fakeServer }
        .map { s -> s.title to { addAccount(s, null) } })

    private fun askRemove(a: Account) {
        val drafts = outbox.drafts.of(a)
        if (drafts.any { it.state == State.SENDING }) {
            status = context.getString(R.string.still_sending)
            return
        }
        val also = if (drafts.isEmpty()) "" else "\n\n" + resources.getQuantityString(R.plurals.drafts_too, drafts.size, drafts.size)
        confirmNo(context, context.getString(R.string.confirm_remove, a.address) + also) {
            worker.cancel()
            worker.disconnect()
            accounts.remove(a)
            cache.remove(a)
            check.clearNotice(a)
            drafts.forEach { outbox.drafts.remove(it.id) }
            accountChanged(refresh = false)
        }
    }

    private fun askLink(link: Link) {
        val whole = oneLine(link.url).let { if (it.length > 300) it.take(300) + "…" else it }
        if (link.url.startsWith("mailto:", ignoreCase = true)) return write(goesTo(link.url))
        val message = context.getString(R.string.goes_to, goesTo(link.url)) + "\n\n" + whole
        AlertDialog.Builder(context)
            .setMessage(message)
            .setPositiveButton(R.string.open_browser) { _, _ ->
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)).addCategory(Intent.CATEGORY_BROWSABLE))
                } catch (_: ActivityNotFoundException) {
                    showText(context, context.getString(R.string.no_browser))
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    // === SECTION: Drawing ===

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        opened?.let { if (loaded) show(it, blocks) }
    }

    private fun lines(s: String, size: Float, color: Int, bold: Boolean = false, max: Int = Int.MAX_VALUE, inset: Int = 0): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        paint.textSize = size * unit
        paint.color = color
        if (bold) paint.typeface = Typeface.DEFAULT_BOLD
        val w = width - (12 * unit).toInt() - inset
        return StaticLayout.Builder.obtain(s, 0, s.length, paint, maxOf(w, 1))
            .setIncludePad(false)
            .setLineSpacing(2 * unit, 1f)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE)
            .setMaxLines(max)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
    }

    /** Lays the message out, or only its header while [blocks] is null. */
    private fun show(h: Header, blocks: List<Block>?) {
        this.blocks = blocks
        loaded = blocks != null
        scroll = 0
        focus = -1
        if (width == 0) return
        val gap = (6 * unit).toInt()
        val inset = (4 * unit).toInt()
        val out = ArrayList<Item>()
        var y = gap
        fun add(block: Block?, vararg layouts: StaticLayout) {
            val tall = layouts.sumOf { it.height } + if (block is Link || block is FileInfo) gap else 0
            out.add(Item(block, layouts.toList(), y, tall))
            y += tall + gap
        }
        val sent = box == Box.SENT
        val who = if (sent) context.getString(R.string.to, h.to) else h.from.ifEmpty { context.getString(R.string.unknown_sender) }
        add(null, *listOfNotNull(
            lines(who, 16f, Color.WHITE, bold = true),
            if (sent || h.address == h.from || h.address.isEmpty()) null else lines(h.address, 13f, DIM),
            lines(h.subject.ifEmpty { context.getString(R.string.no_subject) }, 15f, Color.WHITE),
            lines(longDate(h.date, DateFormat.is24HourFormat(context)), 13f, DIM),
        ).toTypedArray())
        if (blocks != null && blocks.none { it !is FileInfo && it !is Origin }) add(null, lines(context.getString(R.string.no_text), 15f, DIM))
        for (b in blocks.orEmpty()) when (b) {
            is Words -> add(b, lines(b.text, 15f, Color.WHITE))
            is Link -> {
                val host = goesTo(b.url)
                add(b, lines(b.label.ifEmpty { context.getString(R.string.link) }, 15f, Color.WHITE, bold = true, max = 3, inset = 2 * inset),
                    lines(context.getString(R.string.goes_to, host), 13f, DIM, max = 2, inset = 2 * inset))
            }
            is FileInfo -> add(b, lines(context.getString(R.string.file, b.name), 15f, Color.WHITE, max = 2, inset = 2 * inset),
                lines(context.getString(R.string.about, sizeText(b.size)), 13f, DIM, inset = 2 * inset))
            Cut -> add(b, lines(context.getString(R.string.cut), 15f, DIM))
            is Origin -> Unit
        }
        items = out
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val right: String
        val hint: Int
        if (opened != null) {
            drawMessage(canvas)
            right = context.getString(R.string.position, selected + 1, listing.headers.size)
            hint = when (items.getOrNull(focus)?.block) {
                is Link -> R.string.ok_link
                is FileInfo -> R.string.ok_file
                else -> if (scroll < lastScroll()) R.string.ok_down else 0
            }
        } else {
            drawList(canvas)
            val unread = listing.headers.count { !it.seen }
            val name = accounts.current?.let { a -> if (accounts.all.count { it.service == a.service } > 1) a.address else a.service.title }.orEmpty()
            right = if (unread > 0 && box != Box.DRAFTS) context.getString(R.string.unread, name, unread) else name
            hint = when {
                accounts.current == null -> R.string.ok_add
                selected < listing.headers.size -> R.string.ok_open
                listing.headers.isEmpty() -> if (busy) 0 else if (words == null) R.string.ok_get else if (inText) R.string.ok_again else R.string.ok_text
                else -> R.string.ok_older
            }
        }
        drawStatus(canvas)
        fill.color = HEADER
        canvas.drawRect(0f, 0f, width.toFloat(), bar.toFloat(), fill)
        canvas.drawRect(0f, (height - foot).toFloat(), width.toFloat(), height.toFloat(), fill)
        val title = context.getString(if (opened != null) R.string.message else if (accounts.current == null) R.string.app_name else box.title)
        val found = words?.takeIf { opened == null }?.let { context.getString(R.string.found, it, title) }
        val used = drawText(canvas, found ?: title, 6f, 13f, 16f, Color.WHITE, bold = true, room = 150f)
        drawText(canvas, right, 234f, 13f, 13f, DIM, right = true, room = width / unit - used - 24)
        drawText(canvas, context.getString(R.string.menu), 6f, 308.5f, 14f, Color.WHITE)
        if (hint != 0) drawText(canvas, context.getString(hint), 234f, 308.5f, 14f, Color.WHITE, right = true)
    }

    private fun drawList(canvas: Canvas) {
        val headers = listing.headers
        if (headers.isEmpty()) {
            if (busy) return
            val message = if (accounts.current == null) R.string.welcome else if (words != null) if (inText) R.string.nothing_found else R.string.nothing_in_names
                else if (listing.validity == 0L) R.string.not_loaded else R.string.empty
            val lines = lines(context.getString(message), 16f, Color.WHITE)
            canvas.save()
            canvas.translate(6 * unit, bar + 20 * unit)
            lines.draw(canvas)
            canvas.restore()
            return
        }
        top = top.coerceIn(maxOf(0, selected - ROWS + 1), selected).coerceAtMost(maxOf(0, rows() - ROWS))
        val row = 45f
        val now = System.currentTimeMillis()
        val clock24 = DateFormat.is24HourFormat(context)
        for (i in top until minOf(rows(), top + ROWS)) {
            val y = 26 + (i - top) * row
            val on = i == selected
            if (on) {
                fill.color = SELECTED
                canvas.drawRect(0f, y * unit, width.toFloat(), (y + row - 1) * unit, fill)
            }
            fill.color = HEADER
            canvas.drawRect(0f, (y + row - 1) * unit, width.toFloat(), (y + row) * unit, fill)
            val strong = if (on) Color.BLACK else Color.WHITE
            val weak = if (on) Color.BLACK else DIM
            val h = headers.getOrNull(i)
            if (h == null) {
                drawText(canvas, context.getString(R.string.load_older), 18f, y + 22, 16f, strong)
                continue
            }
            if (!h.seen) {
                fill.color = strong
                fill.isAntiAlias = true
                canvas.drawCircle(9 * unit, (y + 13) * unit, 4 * unit, fill)
            }
            val date = drawText(canvas, shortDate(h.date, now, clock24), 234f, y + 13, 13f, weak, right = true)
            val who = when (box) {
                Box.SENT -> context.getString(R.string.to, h.to)
                Box.DRAFTS -> h.to.ifEmpty { context.getString(R.string.nobody_yet) }
                else -> h.from.ifEmpty { context.getString(R.string.unknown_sender) }
            }
            drawText(canvas, who, 18f, y + 13, 16f, strong, bold = !h.seen, room = 210 - date)
            val mark = if (box == Box.DRAFTS && !h.seen) context.getString(R.string.unsent_mark) else ""
            val subject = mark + h.subject.ifEmpty { context.getString(R.string.no_subject) }
            drawText(canvas, subject, 18f, y + 32, 14f, if (h.seen) weak else strong, bold = !h.seen, room = if (h.files) 194f else 216f)
            if (h.files) drawPage(canvas, 223f, y + 26, weak)
        }
    }

    /** A sheet of paper: this message has files. */
    private fun drawPage(canvas: Canvas, x: Float, y: Float, color: Int) {
        fill.color = color
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = unit
        canvas.drawRect(x * unit, y * unit, (x + 10) * unit, (y + 12) * unit, fill)
        canvas.drawLine((x + 3) * unit, (y + 4) * unit, (x + 8) * unit, (y + 4) * unit, fill)
        canvas.drawLine((x + 3) * unit, (y + 8) * unit, (x + 8) * unit, (y + 8) * unit, fill)
        fill.style = Paint.Style.FILL
    }

    private fun drawMessage(canvas: Canvas) {
        val left = 6 * unit
        canvas.save()
        canvas.clipRect(0, bar, width, height - foot)
        items.forEachIndexed { i, item ->
            if (item.y + item.height < scroll || item.y > scroll + page) return@forEachIndexed
            var y = (bar + item.y - scroll).toFloat()
            if (item.canFocus) {
                fill.color = if (i == focus) SELECTED else DIM
                if (i != focus) {
                    fill.style = Paint.Style.STROKE
                    fill.strokeWidth = unit
                }
                canvas.drawRect(3 * unit, y, width - 5 * unit, y + item.height, fill)
                fill.style = Paint.Style.FILL
                y += 3 * unit
            }
            for ((n, layout) in item.layouts.withIndex()) {
                if (item.canFocus) layout.paint.color = if (i == focus) Color.BLACK else if (n == 0) Color.WHITE else DIM
                canvas.save()
                canvas.translate(if (item.canFocus) left + 2 * unit else left, y)
                layout.draw(canvas)
                canvas.restore()
                y += layout.height
            }
            if (i == 0) {
                fill.color = HEADER
                canvas.drawRect(0f, y + 2 * unit, width.toFloat(), y + 3 * unit, fill)
            }
        }
        canvas.restore()
        val whole = items.lastOrNull()?.let { it.y + it.height } ?: 0
        if (whole > page) {
            fill.color = DIM
            val size = maxOf(12 * unit, page.toFloat() * page / whole)
            val y = bar + (page - size) * scroll / (whole - page)
            canvas.drawRect(width - 3 * unit, y, width.toFloat(), y + size, fill)
        }
    }

    /** What is happening, or what went wrong, just above the bottom bar. */
    private fun drawStatus(canvas: Canvas) {
        val lines = lines(status ?: return, 14f, Color.WHITE)
        val y = height - foot - lines.height - 8 * unit
        fill.color = Color.BLACK
        canvas.drawRect(0f, y, width.toFloat(), (height - foot).toFloat(), fill)
        fill.color = SELECTED
        canvas.drawRect(0f, y, width.toFloat(), y + 2 * unit, fill)
        canvas.save()
        canvas.translate(6 * unit, y + 5 * unit)
        lines.draw(canvas)
        canvas.restore()
    }

    /** Draws one line, in units of 1/320 of the height, and returns its width. */
    private fun drawText(
        canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false, right: Boolean = false,
        room: Float = Float.MAX_VALUE,
    ): Float {
        text.color = color
        text.textSize = size * unit
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        text.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
        val fitting = TextUtils.ellipsize(s, text, room * unit, TextUtils.TruncateAt.END).toString()
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(fitting, x * unit, (y + size * 0.36f) * unit, text)
        return text.measureText(fitting) / unit
    }
}
