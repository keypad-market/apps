package io.github.djmcc34.mailslot

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on the phone and needs the internet: badssl.com offers bad certificates on purpose. The account is made up. */
@RunWith(AndroidJUnit4::class)
class CertificateTest {
    private fun refused(host: String) {
        val e = assertThrows(Exception::class.java) { Server(Account(1, Service.GMAIL, "nobody"), "none", 443, host).close() }
        assertEquals("$host: $e", Problem.UNSAFE, problem(e))
        val s = assertThrows(SendException::class.java) { sendTo(443, host) }
        assertEquals("$host: $s", Problem.UNSAFE, problem(s))
    }

    private fun sendTo(port: Int, host: String) =
        send(Account(1, Service.GMAIL, "nobody"), "none", Draft(1, 1, "nobody@mail.example", messageId = "<1@x>"), port, host = host)

    @Test
    fun aCertificateOfAnotherServerIsRefused() = refused("wrong.host.badssl.com")

    @Test
    fun anExpiredCertificateIsRefused() = refused("expired.badssl.com")

    @Test
    fun aHomemadeCertificateIsRefused() = refused("self-signed.badssl.com")

    /** The sending port answers, but not in the language of the reading port, so this never gets to signing in. */
    @Test
    fun theRealServersAreTrusted() {
        for (host in listOf("smtp.gmail.com", "smtp.mail.yahoo.com")) {
            val e = assertThrows(Exception::class.java) { Server(Account(1, Service.GMAIL, "nobody"), "none", 465, host) }
            assertTrue("$host: $e", problem(e) in listOf(Problem.LOST, Problem.OTHER))
        }
    }

    /** The same the other way round: the reading port in place of the sending one. */
    @Test
    fun theRealServersAreTrustedForSending() {
        for (host in listOf("imap.gmail.com", "imap.mail.yahoo.com")) {
            val e = assertThrows(SendException::class.java) { sendTo(993, host) }
            assertTrue("$host: $e", problem(e) in listOf(Problem.LOST, Problem.OTHER))
        }
    }

    @Test
    fun noSuchServer() {
        val e = assertThrows(Exception::class.java) { Server(Account(1, Service.GMAIL, "nobody"), "none", 993, "nothing.invalid") }
        assertEquals(Problem.NO_INTERNET, problem(e))
    }
}
