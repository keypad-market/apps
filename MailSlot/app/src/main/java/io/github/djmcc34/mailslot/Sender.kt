package io.github.djmcc34.mailslot

import android.content.Context
import android.os.Handler
import android.os.Looper
import jakarta.activation.DataHandler
import jakarta.activation.DataSource
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Part
import jakarta.mail.Session
import jakarta.mail.internet.AddressException
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeMultipart
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException
import org.eclipse.angus.mail.smtp.SMTPSendFailedException
import org.eclipse.angus.mail.smtp.SMTPSenderFailedException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.Date
import java.util.Properties
import java.util.UUID
import java.util.concurrent.Executors

/** [maybeSent] is true when the connection was lost at a point where the message may have gone out. */
class SendException(val maybeSent: Boolean, val refusal: String?, cause: Throwable) : Exception(cause)

fun newMessageId(address: String) = "<${UUID.randomUUID()}@${address.substringAfterLast('@')}>"

/** The addresses in what was typed, separated by commas, semicolons or spaces, or null if one of them can't be right. */
fun addresses(typed: String): List<String>? {
    val all = typed.split(',', ';', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }
    if (all.isEmpty()) return null
    for (a in all) try {
        InternetAddress(a, true)
        if (!Regex("[^@]+@[^@.]+(\\.[^@.]+)+|[^@]+@localhost").matches(a)) return null
    } catch (_: AddressException) {
        return null
    }
    return all.distinctBy { it.lowercase() }
}

fun replySubject(subject: String) = if (subject.startsWith("re:", ignoreCase = true)) subject else "Re: $subject".trim()

const val MAX_QUOTE = 10_000

/** The message that is answered, as text with "> " in front of each line. */
fun quote(who: String, date: String, blocks: List<Block>): String {
    val text = blocks.mapNotNull {
        when (it) {
            is Words -> it.text
            is Link -> if (it.label.isEmpty()) it.url else "${it.label} <${it.url}>"
            else -> null
        }
    }.joinToString("\n")
    val cut = if (text.length > MAX_QUOTE) text.take(MAX_QUOTE) + "…" else text
    return "On $date, $who wrote:\n" + cut.split('\n').joinToString("\n") { if (it.isEmpty() || it.startsWith(">")) ">$it" else "> $it" }
}

/** A file as a part of a message. It is read while it goes out, never into memory as a whole. */
private fun filePart(f: File, type: String) = MimeBodyPart().apply {
    dataHandler = DataHandler(object : DataSource {
        // A mail or a set of parts, named as such, would be taken apart instead of shown as a file.
        override fun getContentType() = if (type.startsWith("message/") || type.startsWith("multipart/")) "application/octet-stream" else type
        override fun getInputStream() = f.inputStream()
        override fun getOutputStream() = throw IOException()
        override fun getName() = f.name
    })
    fileName = f.name
    disposition = Part.ATTACHMENT
    setHeader("Content-Transfer-Encoding", "base64")
}

/** Sends once and never tries again. Returns when the server has taken the message, else throws a [SendException]. */
fun send(
    account: Account, password: String, d: Draft, port: Int = account.service.smtpPort, timeout: Int = 90_000,
    host: String = account.service.smtpHost, files: List<File> = emptyList(), type: (String) -> String = ::typeOf,
) {
    val protocol = if (account.service.tls) "smtps" else "smtp"
    val settings = Properties()
    for ((name, value) in mapOf(
        "auth" to true, "connectiontimeout" to 20_000, "timeout" to timeout, "writetimeout" to 60_000, "localhost" to "localhost",
    )) settings["mail.$protocol.$name"] = value.toString()
    settings["mail.$protocol.ssl.hostnameverifier"] = checkedName
    val session = Session.getInstance(settings)

    var written = false // up to the end, so that only the full stop that ends a message is missing
    val m = object : MimeMessage(session) {
        // The same draft always gets the same number. If it does arrive twice, mail services can tell that it is one message.
        override fun updateMessageID() = setHeader("Message-ID", d.messageId)
        override fun writeTo(os: OutputStream, ignoreList: Array<out String>?) {
            super.writeTo(os, ignoreList)
            written = true
        }
    }
    val transport = session.getTransport(protocol)
    try {
        m.setFrom(InternetAddress(account.address))
        m.setRecipients(Message.RecipientType.TO, addresses(d.to).orEmpty().map { InternetAddress(it) }.toTypedArray())
        m.setSubject(oneLine(d.subject), "UTF-8")
        if (d.inReplyTo.isNotEmpty()) {
            m.setHeader("In-Reply-To", d.inReplyTo)
            m.setHeader("References", "${d.references} ${d.inReplyTo}".trim())
        }
        m.sentDate = Date()
        val text = if (d.quote.isEmpty()) d.body else d.body.trimEnd() + "\n\n" + d.quote
        if (files.isEmpty()) m.setText(text, "UTF-8") else m.setContent(MimeMultipart().apply {
            addBodyPart(MimeBodyPart().apply { setText(text, "UTF-8") })
            for (f in files) addBodyPart(filePart(f, type(f.name)))
        })
        m.saveChanges()
        transport.connect(host, port, account.address, password)
        transport.sendMessage(m, m.allRecipients)
    } catch (e: Exception) {
        val refusal = refusal(e)
        throw SendException(written && refusal == null, refusal, e)
    } finally {
        // The message is on its way or not by now; trouble with saying goodbye doesn't change that.
        try {
            transport.close()
        } catch (_: MessagingException) {
        }
    }
}

/** What a draft is after a failed try. A try that surely failed doesn't undo that an earlier one may have worked. */
fun afterFailure(d: Draft, e: SendException) = d.copy(state = if (e.maybeSent || d.state == State.MAYBE) State.MAYBE else State.FAILED)

/** What the server said when it clearly turned the message down. */
private fun refusal(e: Throwable): String? = generateSequence(e) { it.cause }.take(10).firstNotNullOfOrNull {
    val (code, text) = when (it) {
        is SMTPAddressFailedException -> it.returnCode to it.message
        is SMTPSenderFailedException -> it.returnCode to it.message
        is SMTPSendFailedException -> it.returnCode to it.message
        else -> 0 to null
    }
    if (code in 400..599) oneLine(text).take(200) else null
}

/** Sends in the background, also when the screen is closed meanwhile. There is one for the whole app. */
class Outbox private constructor(context: Context) {
    val drafts = Drafts(context.filesDir.resolve("drafts"))
    private val thread = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Called on the main thread; without an error the message was sent. */
    var listener: ((Draft, SendException?) -> Unit)? = null

    fun send(account: Account, password: String, d: Draft) {
        if (!drafts.startSending(d)) return
        thread.execute {
            val error = try {
                send(account, password, d, files = drafts.files(d.id))
                null
            } catch (e: SendException) {
                e
            }
            if (error == null) drafts.remove(d.id) else drafts.save(afterFailure(d, error))
            main.post { listener?.invoke(d, error) }
        }
    }

    companion object {
        private var only: Outbox? = null
        fun get(context: Context) = only ?: Outbox(context.applicationContext).also { only = it }
    }
}
