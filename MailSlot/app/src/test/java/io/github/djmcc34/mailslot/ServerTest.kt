package io.github.djmcc34.mailslot

import com.icegreen.greenmail.store.MailFolder
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import jakarta.mail.Flags
import jakarta.mail.Session
import jakarta.mail.internet.MimeMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Date
import java.util.Properties

/** Against a real IMAP server program that runs inside the test. */
class ServerTest {
    init {
        beForgiving()
    }

    private val mail = GreenMail(ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_IMAP))
    private val account = Account(1, Service.FAKE, "me")
    private lateinit var inbox: MailFolder
    private lateinit var server: Server

    @Before
    fun connect() {
        mail.start()
        val user = mail.setUser("me@localhost", "me", "pw")
        inbox = mail.managers.imapHostManager.getInbox(user)
        server = Server(account, "pw", mail.imap.port)
    }

    @After
    fun close() {
        server.close()
        mail.stop()
    }

    private fun add(raw: ByteArray, folder: MailFolder = inbox) =
        folder.appendMessage(MimeMessage(Session.getInstance(Properties()), ByteArrayInputStream(raw)), Flags(), Date())

    private fun add(range: IntRange) = range.forEach { add("From: a@b.example\r\nSubject: $it\r\n\r\nBody $it\r\n".toByteArray()) }

    private fun sample(name: String): Pair<Header, List<Block>> {
        add(File("src/test/resources/mail/$name.eml").readBytes())
        val l = server.refresh(Box.INBOX, Listing())
        return l.headers[0] to server.open(Box.INBOX, l, l.headers[0].uid).filter { it !is Origin }
    }

    private fun subjects(l: Listing) = l.headers.map { it.subject.toInt() }

    @Test
    fun wrongPassword() {
        val e = assertThrows(Exception::class.java) { Server(account, "wrong", mail.imap.port) }
        assertEquals(Problem.SIGN_IN, problem(e))
    }

    @Test
    fun searchesOnTheServer() {
        val trash = mail.managers.imapHostManager.createMailbox(mail.managers.userManager.getUser("me"), "Trash")
        add(1..60)
        add("From: Aunt Rosa <r@b.example>\r\nSubject: Lunch\r\n\r\nBring the pie\r\n".toByteArray())
        add("From: x@b.example\r\nSubject: =?UTF-8?B?0JrQvdC40LPQsA==?=\r\n\r\nPie\r\n".toByteArray())
        fun subjects(words: String) = server.search(Box.INBOX, words, inText = true).headers.map { it.subject }
        // GreenMail only finds complete addresses; real servers also find parts and names.
        assertEquals(listOf("Lunch"), subjects("r@b.example  PIE"))
        assertEquals(listOf("\u041a\u043d\u0438\u0433\u0430", "Lunch"), subjects("pie"))
        assertEquals(emptyList<String>(), subjects("r@b.example cake"))
        assertEquals(listOf("Lunch"), server.search(Box.INBOX, "lunch", false).headers.map { it.subject })
        assertEquals(emptyList<Header>(), server.search(Box.INBOX, "pie", false).headers)

        var l = server.search(Box.INBOX, "body", true)
        assertEquals((60 downTo 36).toList(), subjects(l))
        assertTrue(l.more)
        l = server.search(Box.INBOX, "body", true, l)
        // The last one known is deleted elsewhere.
        server.moveToTrash(Box.INBOX, l, l.headers.last().uid)
        l = server.search(Box.INBOX, "body", true, l)
        assertEquals((60 downTo 1).toList(), subjects(l))
        assertFalse(l.more)
    }

    @Test
    fun downloadsAFileAsItWas() {
        val bytes = ByteArray(200_000) { (it * 31 + it / 7).toByte() }
        fun file(name: String, data: ByteArray) = "Content-Type: application/pdf; name=\"$name\"\r\nContent-Disposition: attachment\r\n" +
            "Content-Transfer-Encoding: base64\r\n\r\n" + java.util.Base64.getMimeEncoder().encodeToString(data) + "\r\n"
        fun mixed(edge: String, vararg parts: String) =
            "Content-Type: multipart/mixed; boundary=$edge\r\n\r\n" + parts.joinToString("") { "--$edge\r\n$it" } + "--$edge--\r\n"
        val inner = "Content-Type: message/rfc822\r\n\r\nSubject: inner\r\n" + mixed("bb", "\r\nHello\r\n", file("b.pdf", bytes.copyOf(5)))
        add(("Subject: files\r\n" + mixed("aa", "\r\nText\r\n", file("a.pdf", bytes), inner)).toByteArray())
        add(("Subject: only a file\r\n" + file("c.pdf", bytes.copyOf(7))).toByteArray())
        val l = server.refresh(Box.INBOX, Listing())
        fun files(i: Int) = server.open(Box.INBOX, l, l.headers[i].uid).filterIsInstance<FileInfo>()
        fun load(i: Int, f: FileInfo): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            var last = 0L
            server.download(Box.INBOX, l, l.headers[i].uid, f.path, out) { last = it }
            assertEquals(out.size().toLong(), last)
            return out.toByteArray()
        }
        assertEquals(listOf("a.pdf", "b.pdf"), files(1).map { it.name })
        assertTrue(bytes.contentEquals(load(1, files(1)[0])))
        assertTrue(bytes.copyOf(5).contentEquals(load(1, files(1)[1])))
        assertTrue(bytes.copyOf(7).contentEquals(load(0, files(0).single())))
        assertThrows(GoneException::class.java) { load(0, FileInfo("x", 1, "9.9")) }
    }

    /** The connection breaks in the middle of a file. */
    @Test
    fun aLostConnectionIsCalledThat() {
        add("Subject: f\r\nContent-Type: application/pdf\r\n\r\n${"x".repeat(500_000)}\r\n".toByteArray())
        java.net.ServerSocket(0).use { relay ->
            kotlin.concurrent.thread(isDaemon = true) {
                val phone = relay.accept()
                val real = java.net.Socket("127.0.0.1", mail.imap.port)
                kotlin.concurrent.thread(isDaemon = true) { runCatching { phone.getInputStream().copyTo(real.getOutputStream()) } }
                val buffer = ByteArray(8192)
                var total = 0
                while (total < 200_000) {
                    val n = real.getInputStream().read(buffer)
                    if (n < 0) break
                    phone.getOutputStream().write(buffer, 0, n)
                    total += n
                }
                phone.close()
                real.close()
            }
            val s = Server(account, "pw", relay.localPort)
            val l = s.refresh(Box.INBOX, Listing())
            val e = assertThrows(Exception::class.java) {
                s.download(Box.INBOX, l, l.headers[0].uid, "1", java.io.ByteArrayOutputStream()) {}
            }
            assertEquals("$e", Problem.LOST, problem(e))
        }
    }

    @Test
    fun aStoppedDownloadEnds() {
        add("Subject: f\r\nContent-Type: application/pdf\r\n\r\n${"x".repeat(100_000)}\r\n".toByteArray())
        val l = server.refresh(Box.INBOX, Listing())
        val out = java.io.ByteArrayOutputStream()
        assertThrows(java.io.InterruptedIOException::class.java) {
            server.download(Box.INBOX, l, l.headers[0].uid, "1", out) { server.cancelled = true }
        }
        assertTrue(out.size() < 100_000)
    }

    @Test
    fun pagesThroughTheInbox() {
        assertEquals(emptyList<Header>(), server.refresh(Box.INBOX, Listing()).headers)
        add(1..60)
        var l = server.refresh(Box.INBOX, Listing())
        assertEquals((60 downTo 36).toList(), subjects(l))
        assertTrue(l.more)
        l = server.older(Box.INBOX, l)
        assertEquals((60 downTo 11).toList(), subjects(l))
        l = server.older(Box.INBOX, l)
        assertEquals((60 downTo 1).toList(), subjects(l))
        assertFalse(l.more)
    }

    @Test
    fun refreshFindsWhatChanged() {
        add(1..30)
        var l = server.refresh(Box.INBOX, Listing())
        add(31..33)
        inbox.getMessage(l.headers[2].uid).setFlag(Flags.Flag.SEEN, true) // 28 read elsewhere
        inbox.getMessage(l.headers[0].uid).setFlag(Flags.Flag.DELETED, true) // 30 deleted elsewhere
        inbox.expunge()
        l = server.refresh(Box.INBOX, l)
        assertEquals(listOf(33, 32, 31) + (29 downTo 6), subjects(l))
        assertEquals(listOf("28"), l.headers.filter { it.seen }.map { it.subject })
        assertTrue(l.more)
    }

    @Test
    fun aGapOfManyNewMessagesIsNotHidden() {
        add(1..10)
        var l = server.refresh(Box.INBOX, Listing())
        add(11..50)
        l = server.refresh(Box.INBOX, l)
        assertEquals((50 downTo 26).toList(), subjects(l))
        l = server.older(Box.INBOX, l)
        assertEquals((50 downTo 1).toList(), subjects(l))
    }

    @Test
    fun olderWorksWhenTheLastOneWasDeleted() {
        add(1..60)
        var l = server.refresh(Box.INBOX, Listing())
        inbox.getMessage(l.headers.last().uid).setFlag(Flags.Flag.DELETED, true)
        inbox.expunge()
        l = server.older(Box.INBOX, l)
        assertEquals(35, subjects(l)[25])
        assertEquals(subjects(l).distinct(), subjects(l))
    }

    @Test
    fun newNumbersOnTheServerEmptyTheList() {
        add(1..3)
        val l = server.refresh(Box.INBOX, Listing())
        assertEquals(3, server.refresh(Box.INBOX, l.copy(validity = 7)).headers.size)
        assertThrows(GoneException::class.java) { server.open(Box.INBOX, l.copy(validity = 7), l.headers[0].uid) }
        assertThrows(GoneException::class.java) { server.open(Box.INBOX, l, 9999) }
    }

    @Test
    fun openingMarksAsRead() {
        add(1..1)
        val l = server.refresh(Box.INBOX, Listing())
        assertFalse(l.headers[0].seen)
        assertEquals(Words("Body 1"), server.open(Box.INBOX, l, l.headers[0].uid)[1])
        assertTrue(server.refresh(Box.INBOX, l).headers[0].seen)
    }

    @Test
    fun otherFoldersAreFoundByName() {
        val user = mail.managers.userManager.getUser("me")
        val trash = mail.managers.imapHostManager.createMailbox(user, "Bin")
        add("Subject: 1\r\n\r\nx".toByteArray(), trash)
        assertEquals(1, server.refresh(Box.TRASH, Listing()).headers.size)
        assertThrows(GoneException::class.java) { server.refresh(Box.SENT, Listing()) }
    }

    @Test
    fun plain() {
        val (h, blocks) = sample("01-plain")
        assertEquals("Aunt Rosa", h.from)
        assertEquals("rosa@mail.example", h.address)
        assertFalse(h.files)
        assertEquals(
            listOf(
                Words("Hi,\n\nLunch is at noon this Sunday. Can you bring the pie again this year? Everybody asked for it.\n\nDirections:"),
                Link("", "https://maps.example/route?to=rosa"), Words("Love,\nRosa"),
            ), blocks,
        )
    }

    @Test
    fun html() {
        val (_, blocks) = sample("02-html")
        assertEquals(
            listOf(
                Words("Hello reader,\n\n“The Long Winter” is due back on Tuesday, December 29. You can keep it two more weeks:"),
                Link("Renew my book", "https://citylibrary.example/renew?id=1&b=2"),
                Words("- Café open till 5\n- 1 < 2 — 📚\n\nBad link"),
                Link("https://www.mybank.example", "https://www.mybank.example@evil.example/login"),
            ), blocks,
        )
    }

    @Test
    fun missingHeaders() {
        val (h, blocks) = sample("03-no-subject")
        assertEquals("", h.subject)
        assertEquals("", h.from)
        assertEquals(listOf(Words("No sender, no subject, no type.")), blocks)
    }

    @Test
    fun oddAlphabets() {
        val (ru, ruText) = sample("04-koi8")
        assertEquals("Книжный клуб/Встреча в пятницу", "${ru.from}/${ru.subject}")
        assertEquals(listOf(Words("Привет! Ждём вас в пятницу.")), ruText)
        val (ja, jaText) = sample("05-japanese")
        assertEquals("山田/日本語", "${ja.from}/${ja.subject}")
        assertEquals(listOf(Words("こんにちは、元気ですか。")), jaText)
        val (he, heText) = sample("06-hebrew")
        assertEquals("דוד/שלום 123", "${he.from}/${he.subject}")
        assertEquals(listOf(Words("שלום, מה שלומך?")), heText)
        val (raw, rawText) = sample("07-raw-headers")
        assertEquals("Café Zoë/Menü für Samstag", "${raw.from}/${raw.subject}")
        assertEquals(listOf(Words("Käse, Brot, Äpfel")), rawText)
    }

    @Test
    fun attachmentsAreListedNotLoaded() {
        val (h, blocks) = sample("08-attachment")
        assertTrue(h.files)
        assertEquals(Words("Twelve posts, drawing attached."), blocks[0])
        val file = blocks[1] as FileInfo
        assertEquals("précis.pdf", file.name)
        assertEquals("1", file.path)
        assertTrue("${file.size}", file.size in 5000..5300)
        assertEquals(2, blocks.size)
        val (_, scan) = sample("13-only-file")
        assertEquals("scan.png", (scan.single() as FileInfo).name)
    }

    @Test
    fun forwardedMessage() {
        assertEquals(listOf(Words("See below."), Words("----- Recipe -----"), Words("Flour, butter, apples.")), sample("09-forward").second)
    }

    @Test
    fun brokenMessagesStillOpen() {
        assertEquals(listOf(Words("Just text, though it claims to have parts.")), sample("10-broken-multipart").second)
        val (h, blocks) = sample("11-broken-types")
        assertTrue(h.subject, h.subject.contains("half"))
        assertEquals(listOf(Words("Strange but readable: é")), blocks)
        assertEquals(listOf(Words("Only the HTML says something.\nLine 2")), sample("12-empty-plain").second)
    }

    @Test
    fun movesToTheTrashAndNothingElse() {
        val trash = mail.managers.imapHostManager.createMailbox(mail.managers.userManager.getUser("me"), "Trash")
        add(1..3)
        val l = server.refresh(Box.INBOX, Listing())
        inbox.getMessage(l.headers[0].uid).setFlag(Flags.Flag.DELETED, true) // someone else's mark, to be left alone
        server.moveToTrash(Box.INBOX, l, l.headers[1].uid)
        server.moveToTrash(Box.INBOX, l, l.headers[1].uid) // again, as after a lost answer
        assertEquals(listOf(3, 1), subjects(server.refresh(Box.INBOX, l)))
        assertEquals(1, trash.messageCount)
        assertEquals(listOf(2), subjects(server.refresh(Box.TRASH, Listing())))
    }

    @Test
    fun knowsWhatAReplyNeeds() {
        add(("From: a@b.example\r\nReply-To: List <list@b.example>, c@d.example\r\nMessage-ID: <2@b.example>\r\n" +
            "References: <0@b.example>\r\n <1@b.example>\r\n\r\nx").toByteArray())
        val l = server.refresh(Box.INBOX, Listing())
        assertEquals(Origin("<2@b.example>", "<0@b.example> <1@b.example>", "list@b.example, c@d.example"),
            server.open(Box.INBOX, l, l.headers[0].uid)[0])
    }

    @Test
    fun findsASentMessage() {
        val sent = mail.managers.imapHostManager.createMailbox(mail.managers.userManager.getUser("me"), "Sent")
        add("Message-ID: <abc@x.example>\r\n\r\nx".toByteArray(), sent)
        assertTrue(server.wasSent("<abc@x.example>"))
        assertFalse(server.wasSent("<other@x.example>"))
    }
}
