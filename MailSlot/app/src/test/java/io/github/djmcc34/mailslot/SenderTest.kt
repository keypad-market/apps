package io.github.djmcc34.mailslot

import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

class SenderTest {
    init {
        beForgiving() // the first test decides for all of them
    }

    @get:Rule
    val temp = TemporaryFolder()
    private val account = Account(1, Service.FAKE, "me@localhost")
    private val draft = Draft(1, 1, "a@x.example", "Hi", "Text\n.\nmore", messageId = "<1@localhost>")

    /**
     * An SMTP server that misbehaves: at [step] it gives [answer], or hangs up if that is null.
     * Returns the error and how many complete messages it was given.
     */
    private fun failing(step: String, answer: String?, d: Draft = draft, files: List<File> = emptyList()): Pair<SendException, Int> {
        val taken = AtomicInteger()
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { listening ->
            thread(isDaemon = true) {
                try {
                    while (true) listening.accept().use { s ->
                        val input = s.getInputStream().bufferedReader()
                        val out = s.getOutputStream()
                        fun say(text: String) = out.write("$text\r\n".toByteArray())
                        var data = false
                        say("220 hello")
                        while (true) {
                            val line = input.readLine() ?: break
                            val now = if (data) (if (line == ".") "END" else "TEXT") else line.uppercase()
                            if (now == "END") taken.incrementAndGet()
                            if (now.startsWith(step)) {
                                if (answer == null) break
                                say(answer)
                                data = false
                                continue
                            }
                            when {
                                now == "TEXT" -> Unit
                                now.startsWith("EHLO") -> say("250-hi\r\n250 AUTH PLAIN")
                                now.startsWith("AUTH") -> say("235 ok")
                                now == "DATA" -> say("354 go").also { data = true }
                                now == "END" -> say("250 taken").also { data = false }
                                else -> say("250 ok")
                            }
                        }
                    }
                } catch (_: SocketException) {
                }
            }
            val e = assertThrows(SendException::class.java) { send(account, "pw", d, listening.localPort, timeout = 1000, files = files) { "image/jpeg" } }
            Thread.sleep(100) // time for a forbidden second try
            return e to taken.get()
        }
    }

    @Test
    fun aLostConnectionBeforeTheEndMeansNotSent() {
        for (step in listOf("EHLO", "AUTH", "MAIL", "RCPT", "DATA")) {
            val (e, taken) = failing(step, null)
            assertFalse(step, e.maybeSent)
            assertEquals(step, 0, taken)
        }
    }

    @Test
    fun aLostConnectionInTheTextNeverCompletesIt() {
        // Long enough not to fit in the buffers between here and there.
        val (e, taken) = failing("TEXT", null, draft.copy(body = "All work and no play. ".repeat(20) .plus("\n").repeat(20_000)))
        assertFalse(e.maybeSent)
        assertEquals(0, taken)
    }

    @Test
    fun aLostConnectionOrAMissingFileMeansNotSent() {
        val big = temp.newFile("big.jpg").apply { writeBytes(Random(1).nextBytes(8_000_000)) }
        for ((step, files) in listOf("TEXT" to listOf(big), "never" to listOf(big, File(temp.root, "gone.jpg")))) {
            val (e, taken) = failing(step, null, files = files)
            assertFalse(step, e.maybeSent)
            assertEquals(step, 0, taken)
        }
    }

    @Test
    fun filesArriveWhole() {
        val mail = GreenMail(arrayOf(ServerSetup(0, "127.0.0.1", "smtp"), ServerSetup(0, "127.0.0.1", "imap")))
        mail.start()
        try {
            mail.setUser("me@localhost", "me@localhost", "pw")
            val names = listOf("empty.txt", "forwarded.eml", "Grüße 📚 aus einem sehr langen Namen, der nicht in eine Zeile passt.pdf")
            val files = names.mapIndexed { i, n -> temp.newFile(n).apply { writeBytes(Random(i).nextBytes(i * 300_000)) } }
            send(account, "pw", draft.copy(to = "me@localhost"), mail.smtp.port, files = files) { if (it.endsWith("eml")) "message/rfc822" else "application/pdf" }
            val server = Server(account, "pw", mail.imap.port)
            val list = server.refresh(Box.INBOX, Listing())
            assertTrue(list.headers.single().files)
            val blocks = server.open(Box.INBOX, list, list.headers[0].uid)
            assertEquals("Text\n.\nmore", blocks.filterIsInstance<Words>().joinToString("\n") { it.text }.trim())
            val found = blocks.filterIsInstance<FileInfo>()
            assertEquals(names, found.map { it.name })
            for ((f, info) in files zip found) {
                val out = ByteArrayOutputStream()
                server.download(Box.INBOX, list, list.headers[0].uid, info.path, out) {}
                assertArrayEquals(f.readBytes(), out.toByteArray())
            }
        } finally {
            mail.stop()
        }
    }

    @Test
    fun draftsKeepTheirFiles() {
        val dir = File(temp.root, "drafts")
        val drafts = Drafts(dir)
        drafts.save(draft)
        for (text in listOf("one", "two", "three")) drafts.addFile(1, temp.newFile().apply { writeText(text) }, "a/b.jpg")
        drafts.addFile(1, temp.newFile(), "README")
        drafts.addFile(1, temp.newFile(), "README")
        File(dir, "5").mkdir() // left by a removal that was cut off
        assertEquals(listOf("README", "README (2)", "a_b (2).jpg", "a_b (3).jpg", "a_b.jpg"), Drafts(dir).files(1).map { it.name })
        assertEquals("one", drafts.files(1).last().readText())
        assertFalse(File(dir, "5").exists())
        assertEquals(1, drafts.all().size)
        drafts.remove(1)
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }

    @Test
    fun aLostAnswerAtTheEndMeansMaybeAndIsNotRepeated() {
        val (e, taken) = failing("END", null)
        assertTrue(e.maybeSent)
        assertNull(e.refusal)
        assertEquals(1, taken)
        assertEquals(State.MAYBE, afterFailure(draft, e).state)
    }

    @Test
    fun aSecondFailureDoesntHideThatTheFirstTryMayHaveWorked() {
        val e = failing("AUTH", null).first
        assertEquals(State.FAILED, afterFailure(draft, e).state)
        assertEquals(State.MAYBE, afterFailure(draft.copy(state = State.MAYBE), e).state)
    }

    @Test
    fun aClearNoMeansNotSent() {
        for (step in listOf("AUTH", "MAIL", "RCPT", "DATA", "END")) {
            val (e, _) = failing(step, "550 no thanks")
            assertFalse(step, e.maybeSent)
        }
        assertTrue(failing("RCPT", "550 no such person").first.refusal!!.contains("no such person"))
        assertEquals(Problem.SIGN_IN, problem(failing("AUTH", "535 bad password").first))
    }

    @Test
    fun arrivesAsWritten() {
        val mail = GreenMail(arrayOf(ServerSetup(0, "127.0.0.1", "smtp"), ServerSetup(0, "127.0.0.1", "imap")))
        mail.start()
        try {
            mail.setUser("me@localhost", "me@localhost", "pw")
            mail.setUser("you@localhost", "you@localhost", "pw")
            send(account, "pw", Draft(1, 1, "you@localhost; me@localhost", "Grüße\nBcc: x@y.example", "Привет 📚\n.\n" + "long ".repeat(500),
                "On Friday, A wrote:\n> Hi", "<b@x>", "<a@x>", "<1@localhost>"), mail.smtp.port)
            assertEquals(2, mail.receivedMessages.size)
            val m = mail.receivedMessages[0]
            assertEquals("Grüße Bcc: x@y.example", m.subject)
            assertNull(m.getHeader("Bcc"))
            assertEquals("<1@localhost>", m.messageID)
            assertEquals("<b@x>", m.getHeader("In-Reply-To")[0])
            assertEquals("<a@x> <b@x>", m.getHeader("References")[0])
            assertEquals("Привет 📚\n.\n" + "long ".repeat(500).trimEnd() + "\n\nOn Friday, A wrote:\n> Hi",
                (m.content as String).replace("\r\n", "\n").trimEnd())
        } finally {
            mail.stop()
        }
    }

    @Test
    fun checksAddresses() {
        assertEquals(listOf("a@b.example", "c@d.example"), addresses(" a@b.example;c@d.example, A@b.example "))
        for (bad in listOf("", " , ", "a", "a@b", "a@@b.example", "a@b.example\\", "a@b.example c", "a@.example", "<a@b.example")) assertNull(bad, addresses(bad))
    }

    @Test
    fun repliesAreQuoted() {
        assertEquals("Re: Hi", replySubject("Hi"))
        assertEquals("RE: Hi", replySubject("RE: Hi"))
        assertEquals("Re:", replySubject(""))
        assertEquals("On Friday, A wrote:\n> One\n>\n>> two\n> Site <https://x.example>",
            quote("A", "Friday", listOf(Origin("", "", ""), Words("One\n\n> two"), Link("Site", "https://x.example"), FileInfo("f", 1, "1"))))
    }

    @Test
    fun draftsSurviveAndAreSentOnce() {
        val dir = File(temp.root, "drafts")
        val drafts = Drafts(dir)
        val d = draft.copy(id = drafts.newId(), body = "a\tb\\\nc\r", quote = "> q\n", changed = 5)
        drafts.save(d)
        assertEquals(listOf(d), Drafts(dir).all())
        assertTrue(drafts.startSending(d))
        assertFalse(drafts.startSending(d))
        assertEquals(State.SENDING, drafts.get(d.id)!!.state)
        // The app starts anew, so the sending was cut off.
        val later = Drafts(dir)
        assertEquals(State.MAYBE, later.get(d.id)!!.state)
        assertTrue(later.newId() > d.id)
        File(dir, "7.txt").writeText("draft1\nbroken")
        assertEquals(1, later.all().size)
        assertTrue(File(dir, "7.txt").exists())
        later.remove(d.id)
        assertEquals(emptyList<Draft>(), later.all())
    }
}
