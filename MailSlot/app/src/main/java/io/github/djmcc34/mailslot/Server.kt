package io.github.djmcc34.mailslot

import jakarta.mail.AuthenticationFailedException
import jakarta.mail.FetchProfile
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.FolderClosedException
import jakarta.mail.Message
import jakarta.mail.MessageRemovedException
import jakarta.mail.MessagingException
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.Session
import jakarta.mail.Store
import jakarta.mail.StoreClosedException
import jakarta.mail.UIDFolder
import jakarta.mail.internet.ContentType
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimePart
import jakarta.mail.internet.MimeUtility
import jakarta.mail.search.BodyTerm
import jakarta.mail.search.FromStringTerm
import jakarta.mail.search.MessageIDTerm
import jakarta.mail.search.RecipientStringTerm
import jakarta.mail.search.SearchTerm
import jakarta.mail.search.SubjectTerm
import org.eclipse.angus.mail.iap.ConnectionException
import org.eclipse.angus.mail.imap.IMAPFolder
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.UnknownHostException
import java.util.Properties
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

enum class Service(
    val title: String, val domain: String, val imapHost: String, val imapPort: Int, val smtpHost: String, val smtpPort: Int,
    val passwordPage: String, val tls: Boolean = true,
) {
    GMAIL("Gmail", "gmail.com", "imap.gmail.com", 993, "smtp.gmail.com", 465, "myaccount.google.com/apppasswords"),
    YAHOO("Yahoo", "yahoo.com", "imap.mail.yahoo.com", 993, "smtp.mail.yahoo.com", 465, "login.yahoo.com/account/security"),

    /** GreenMail on the PC, for testing over the USB cable. Only offered when R.bool.fake_server is on. */
    FAKE("Fake", "localhost", "127.0.0.1", 3143, "127.0.0.1", 3025, "no page", tls = false),
}

data class Account(val id: Int, val service: Service, val address: String)

/** The name is used in file names. [flag] is how servers mark the folder; [names] are for those that don't. */
enum class Box(val flag: String, vararg val names: String) {
    INBOX("", "INBOX"),

    /** Only on the phone, see Drafts. */
    DRAFTS(""),
    SENT("\\Sent", "Sent", "Sent Mail", "Sent Items"),
    TRASH("\\Trash", "Trash", "Bin", "Deleted Items"),
}

data class Header(
    val uid: Long, val from: String, val address: String, val to: String, val subject: String, val date: Long,
    val seen: Boolean, val files: Boolean,
)

/** Newest first. The server changes [validity] when its message numbers have become meaningless. */
data class Listing(val validity: Long = 0, val headers: List<Header> = emptyList(), val more: Boolean = false)

enum class Problem { SIGN_IN, NO_INTERNET, SLOW, UNSAFE, GONE, LOST, NOT_SAVED, OTHER }

class GoneException : Exception()

/** The phone couldn't store a file. */
class SaveException(cause: Throwable?) : IOException(cause)

fun problem(e: Throwable): Problem {
    val causes = generateSequence(e) { it.cause }.take(10).toList()
    return when {
        causes.any { it is AuthenticationFailedException } -> Problem.SIGN_IN
        causes.any { it is GoneException || it is MessageRemovedException } -> Problem.GONE
        causes.any { it is SaveException } -> Problem.NOT_SAVED
        causes.any { it is SSLException } && causes.any { it is java.security.cert.CertificateException } -> Problem.UNSAFE
        causes.any { it is SSLPeerUnverifiedException } -> Problem.UNSAFE
        causes.any { it is UnknownHostException || it is java.net.SocketException } -> Problem.NO_INTERNET
        causes.any { it is InterruptedIOException } -> Problem.SLOW
        causes.any {
            it is FolderClosedException || it is StoreClosedException || it is ConnectionException || it is EOFException
        } -> Problem.LOST
        else -> Problem.OTHER
    }
}

/** For messages that break the rules. Angus reads this only once, so it has to come before anything else of Angus is used. */
fun beForgiving() {
    for (name in listOf("base64.ignoreerrors", "uudecode.ignoreerrors", "ignoreunknownencoding", "decodefilename",
        "multipart.ignoreexistingboundaryparameter", "multipart.allowempty")) System.setProperty("mail.mime.$name", "true")
    System.setProperty("mail.mime.parameters.strict", "false")
}

/** Angus's own check of the server's name does nothing on Android, so a stranger's certificate would pass. See CertificateTest. */
val checkedName = HostnameVerifier { name, tls ->
    HttpsURLConnection.getDefaultHostnameVerifier().verify(name, tls) || throw SSLPeerUnverifiedException(name)
}

const val PAGE = 25
private const val READ_LIMIT = 512 * 1024
private const val COPY_LIMIT = 2 * 1024 * 1024

/** One signed-in connection. Everything here waits for the network, so it runs on the worker thread. */
class Server(
    val account: Account, password: String, port: Int = account.service.imapPort, host: String = account.service.imapHost,
) {
    private val protocol = if (account.service.tls) "imaps" else "imap"
    private val session: Session
    private val store: Store
    private var folder: IMAPFolder? = null
    private val folderNames = HashMap<Box, String>()

    /** Set from another thread to give up on a long download. */
    @Volatile var cancelled = false

    init {
        beForgiving()
        val settings = Properties()
        for ((name, value) in mapOf(
            "connectiontimeout" to 20_000, "timeout" to 30_000, "writetimeout" to 30_000, "peek" to true,
            "fetchsize" to 64 * 1024, "connectionpoolsize" to 1,
        )) settings["mail.$protocol.$name"] = value.toString()
        settings["mail.$protocol.ssl.hostnameverifier"] = checkedName
        session = Session.getInstance(settings)
        store = session.getStore(protocol)
        store.connect(host, port, account.address, password)
    }

    /** Asks the open folder, because asking the store would open a second connection. */
    val connected get() = folder?.isOpen ?: store.isConnected

    fun close() = try {
        store.close()
    } catch (_: MessagingException) {
    }

    /** Opened anew each time, as that is how the server tells what has changed. */
    private fun select(box: Box): IMAPFolder {
        folder?.let { if (it.isOpen) it.close(false) }
        val f = store.getFolder(folderName(box)) as IMAPFolder
        f.open(Folder.READ_WRITE)
        folder = f
        return f
    }

    private fun folderName(box: Box): String = if (box == Box.INBOX) "INBOX" else folderNames.getOrPut(box) {
        val all = store.defaultFolder.list("*").filterIsInstance<IMAPFolder>()
        val found = all.firstOrNull { f -> f.attributes.any { it.equals(box.flag, ignoreCase = true) } }
            ?: all.firstOrNull { f -> box.names.any { it.equals(f.name, ignoreCase = true) } }
        found?.fullName ?: throw GoneException()
    }

    /** Asks only for flags of what is already [known], and for the headers of at most 25 new messages. */
    fun refresh(box: Box, known: Listing): Listing {
        val f = select(box)
        val validity = f.uidValidity
        val old = (if (validity == known.validity) known.headers else emptyList()).associateBy { it.uid }
        val total = f.messageCount
        if (total == 0) return Listing(validity)
        val newest = f.getMessages(maxOf(1, total - old.size - PAGE + 1), total).reversedArray()
        f.fetch(newest, FetchProfile().apply {
            add(UIDFolder.FetchProfileItem.UID)
            add(FetchProfile.Item.FLAGS)
        })
        val uids = newest.associateWith { f.getUID(it) }
        val lastKnown = newest.indexOfLast { uids[it] in old }
        val wanted = newest.take(if (lastKnown < 0) PAGE else lastKnown + 1)
        val missing = wanted.filter { uids[it] !in old }.take(PAGE)
        fetchHeaders(f, missing)
        // After a gap of more than 25 new messages, what lies behind the gap comes back with "Load older".
        val headers = wanted.takeWhile { uids[it] in old || it in missing }.mapNotNull { m ->
            old[uids[m]]?.copy(seen = m.isSet(Flags.Flag.SEEN)) ?: header(f, m)
        }
        return Listing(validity, headers, total > headers.size)
    }

    fun older(box: Box, known: Listing): Listing {
        val last = known.headers.lastOrNull() ?: return refresh(box, known)
        val f = select(box)
        if (f.uidValidity != known.validity) return refresh(box, known)
        val total = f.messageCount
        // If the last one was deleted meanwhile, start a little too high; doubles are dropped below.
        val end = minOf(total, f.getMessageByUID(last.uid)?.let { it.messageNumber - 1 } ?: (total - known.headers.size + 1))
        if (end < 1) return known.copy(more = false)
        val start = maxOf(1, end - PAGE + 1)
        val messages = f.getMessages(start, end).reversed()
        fetchHeaders(f, messages)
        val uids = known.headers.mapTo(HashSet()) { it.uid }
        return known.copy(headers = known.headers + messages.mapNotNull { header(f, it) }.filter { it.uid !in uids }, more = start > 1)
    }

    private fun fetchHeaders(f: IMAPFolder, messages: List<Message>) {
        if (messages.isEmpty()) return
        f.fetch(messages.toTypedArray(), FetchProfile().apply {
            add(UIDFolder.FetchProfileItem.UID)
            add(FetchProfile.Item.FLAGS)
            add(FetchProfile.Item.ENVELOPE)
            add(FetchProfile.Item.CONTENT_INFO)
        })
    }

    private fun header(f: IMAPFolder, message: Message): Header? {
        val uid = try {
            f.getUID(message)
        } catch (_: MessageRemovedException) {
            return null
        }
        // Angus gives up on the server's summary when a sender is empty ("From: <>"). Then read the header itself.
        val m = if (tolerant { message.subject.orEmpty() } != null) message else tolerant {
            val lines = (message as MimeMessage).allHeaderLines.toList().joinToString("\r\n", postfix = "\r\n\r\n")
            MimeMessage(session, lines.byteInputStream(Charsets.ISO_8859_1))
        } ?: message
        val from = tolerant { m.from?.firstOrNull() as? InternetAddress }
        val to = tolerant { m.getRecipients(Message.RecipientType.TO)?.firstOrNull() as? InternetAddress }
        return Header(
            uid = uid,
            from = name(from),
            address = oneLine(from?.address),
            to = name(to),
            subject = oneLine(repair(tolerant { m.subject }.orEmpty())),
            date = tolerant { m.receivedDate ?: m.sentDate }?.time ?: 0,
            seen = tolerant { message.isSet(Flags.Flag.SEEN) } ?: false,
            files = tolerant { hasFiles(message) } ?: false,
        )
    }

    private fun name(a: InternetAddress?): String =
        oneLine(repair(a?.personal.orEmpty())).ifEmpty { oneLine(a?.address) }

    /** Loads a message and then marks it as read. */
    fun open(box: Box, listing: Listing, uid: Long): List<Block> {
        val f = select(box)
        if (f.uidValidity != listing.validity) throw GoneException()
        val m = f.getMessageByUID(uid) ?: throw GoneException()
        val blocks = arrayListOf<Block>(origin(m, box))
        collect(readable(m), "", blocks)
        m.setFlag(Flags.Flag.SEEN, true)
        // Attachments go last, also when they came before the text.
        return blocks.filter { it !is FileInfo } + blocks.filterIsInstance<FileInfo>()
    }

    private fun origin(m: Message, box: Box): Origin {
        val to = tolerant { if (box == Box.SENT) m.getRecipients(Message.RecipientType.TO) else m.replyTo }
        return Origin(
            oneLine(tolerant { (m as MimeMessage).messageID }),
            oneLine(tolerant { m.getHeader("References")?.firstOrNull() }),
            to.orEmpty().mapNotNull { (it as? InternetAddress)?.address }.joinToString(", ") { oneLine(it) },
        )
    }

    /** Moves a message to the server's Trash. It is fine if it is gone already. */
    fun moveToTrash(box: Box, listing: Listing, uid: Long) {
        val trash = store.getFolder(folderName(Box.TRASH))
        val f = select(box)
        if (f.uidValidity != listing.validity) throw GoneException()
        val m = f.getMessageByUID(uid) ?: return
        f.moveMessages(arrayOf(m), trash)
    }

    /** Whether a message with this number is among the sent ones. */
    fun wasSent(messageId: String): Boolean = find(select(Box.SENT), MessageIDTerm(messageId)).isNotEmpty()

    /**
     * The newest 25 messages with all these words, or the next 25 after the [known] ones. The server does the searching.
     * It also finds words in the hidden code of newsletters, so the text is only searched when asked for.
     */
    fun search(box: Box, words: String, inText: Boolean, known: Listing = Listing()): Listing {
        val f = select(box)
        val before = if (known.validity == f.uidValidity) known.headers else emptyList()
        // One simple question for each place, put together here: Yahoo answers a question with OR in it with nearly everything.
        var found = words.split(Regex("\\s+")).filter { it.isNotEmpty() }.map { w ->
            val who = if (box == Box.SENT) RecipientStringTerm(Message.RecipientType.TO, w) else FromStringTerm(w)
            listOfNotNull(who, SubjectTerm(w), if (inText) BodyTerm(w) else null).flatMapTo(HashSet()) { find(f, it) }
        }.reduce<Set<Int>, Set<Int>> { all, more -> all intersect more }.sortedDescending()
        before.lastOrNull()?.let { last ->
            val end = f.getMessageByUID(last.uid)?.messageNumber
            // If the last one was deleted meanwhile, start a little too high; doubles are dropped below.
            found = if (end == null) found.drop(before.size - 1) else found.filter { it < end }
        }
        val messages = found.take(PAGE).map { f.getMessage(it) }
        fetchHeaders(f, messages)
        val uids = before.mapTo(HashSet()) { it.uid }
        return Listing(f.uidValidity, before + messages.mapNotNull { header(f, it) }.filter { it.uid !in uids }, found.size > PAGE)
    }

    /** Not Folder.search: when a server refuses, that one downloads the whole folder and searches it here. */
    private fun find(f: IMAPFolder, term: SearchTerm): List<Int> =
        (f.doCommand { it.search(term) } as IntArray?)?.toList().orEmpty()

    /** Loads one file, as it was before it was packed for mailing. */
    fun download(box: Box, listing: Listing, uid: Long, path: String, out: OutputStream, progress: (Long) -> Unit) {
        val f = select(box)
        if (f.uidValidity != listing.validity) throw GoneException()
        val m = f.getMessageByUID(uid) ?: throw GoneException()
        copy(part(readable(m), "", path) ?: throw GoneException(), out, Long.MAX_VALUE, progress)
    }

    /** Finds a part by the path that collect() gave it. */
    private fun part(p: Part, at: String, wanted: String): Part? {
        val sub = if (at.isEmpty()) "" else "$at."
        if (!wanted.startsWith(at)) return null
        val content = if (p.isMimeType("multipart/*") || p.isMimeType("message/rfc822")) tolerant { p.content } else null
        return when {
            content is Multipart && content.count > 0 ->
                (0 until content.count).firstNotNullOfOrNull { part(content.getBodyPart(it), "$sub${it + 1}", wanted) }
            content is Message -> part(content, "${sub}1", wanted)
            else -> p.takeIf { at.ifEmpty { "1" } == wanted }
        }
    }

    fun markSeen(box: Box, listing: Listing, uid: Long) {
        val f = select(box)
        if (f.uidValidity == listing.validity) f.getMessageByUID(uid)?.setFlag(Flags.Flag.SEEN, true)
    }

    /** Some messages are so broken that the server can't describe their parts. Those are fetched whole. */
    private fun readable(m: Message): Part = try {
        m.contentType
        if (m.isMimeType("multipart/*")) (m.content as Multipart).count
        m
    } catch (e: MessagingException) {
        rethrowIfLost(e)
        if (m.size > COPY_LIMIT) throw e
        MimeMessage(m as MimeMessage)
    }

    private fun collect(p: Part, path: String, out: MutableList<Block>) {
        if (cancelled) throw InterruptedIOException()
        val sub = if (path.isEmpty()) "" else "$path."
        val content = if (p.isMimeType("multipart/*") || p.isMimeType("message/rfc822")) tolerant { p.content } else null
        when {
            content is Multipart && content.count > 0 -> {
                val parts = (0 until content.count).map { content.getBodyPart(it) to "$sub${it + 1}" }
                if (!p.isMimeType("multipart/alternative")) return parts.forEach { (part, at) -> collect(part, at, out) }
                // The same text several times: the first plain one that has any text, else the last.
                for ((part, at) in parts.filter { it.first.isMimeType("text/plain") } + parts.reversed()) {
                    val found = ArrayList<Block>()
                    collect(part, at, found)
                    if (found.isNotEmpty()) {
                        out.addAll(found)
                        return
                    }
                }
            }
            content is Message -> {
                out.add(Words("----- " + oneLine(repair(tolerant { content.subject }.orEmpty())) + " -----"))
                collect(content, "${sub}1", out)
            }
            isFile(p) -> out.add(fileInfo(p, path.ifEmpty { "1" }))
            else -> {
                val html = p.isMimeType("text/html")
                val text = readText(p, html)
                out.addAll(if (html) htmlToBlocks(text) else plainToBlocks(text))
            }
        }
    }

    private fun isFile(p: Part): Boolean =
        Part.ATTACHMENT.equals(tolerant { p.disposition }, ignoreCase = true) ||
            // Something with parts that can't be told apart is shown as it is.
            !(p.isMimeType("text/plain") || p.isMimeType("text/html") || p.isMimeType("multipart/*"))

    /** Pictures inside the text don't count here: nearly every newsletter has them. */
    private fun hasFiles(p: Part): Boolean {
        val content = if (p.isMimeType("multipart/*")) p.content else null
        if (content is Multipart) return (0 until content.count).any { hasFiles(content.getBodyPart(it)) }
        return isFile(p) && !(p.isMimeType("image/*") && !Part.ATTACHMENT.equals(p.disposition, ignoreCase = true))
    }

    private fun fileInfo(p: Part, path: String): FileInfo {
        val name = oneLine(repair(tolerant { p.fileName }.orEmpty())).ifEmpty { oneLine(p.contentType.substringBefore(';')) }
        val size = maxOf(0, p.size).toLong()
        val base64 = "base64".equals((p as? MimePart)?.encoding, ignoreCase = true)
        return FileInfo(name, if (base64) size * 73 / 100 else size, path)
    }

    private fun readText(p: Part, html: Boolean): String {
        val out = ByteArrayOutputStream()
        copy(p, out, READ_LIMIT.toLong())
        var bytes = out.toByteArray()
        // Don't let a character that was cut in half spoil the guess of the alphabet.
        if (bytes.size >= READ_LIMIT) bytes = bytes.copyOf(bytes.indexOfLast { it >= 0 } + 1)
        val charset = tolerant { ContentType(p.contentType).getParameter("charset") }?.let(MimeUtility::javaCharset)
        return decodeText(bytes, charset, html)
    }

    private fun copy(p: Part, out: OutputStream, limit: Long, progress: (Long) -> Unit = {}) {
        val buffer = ByteArray(16 * 1024)
        var done = 0L
        p.inputStream.use { input ->
            while (done < limit) {
                if (cancelled) throw InterruptedIOException()
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                done += n
                progress(done)
            }
        }
    }

    /** Null for whatever is broken in one message, but not when the connection is gone. */
    private fun <T> tolerant(read: () -> T): T? = try {
        read()
    } catch (e: Exception) {
        rethrowIfLost(e)
        null
    }

    private fun rethrowIfLost(e: Exception) {
        if (e is FolderClosedException || e is StoreClosedException || e is MessageRemovedException || !connected) throw e
    }
}
