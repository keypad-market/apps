package io.github.djmcc34.rabbithole

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import java.net.InetAddress
import java.net.Socket
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * Only in the debug build. With the extra "offline" the app has no connection; without, it goes through tools/bad_connection.py on the PC. It can be
 * started again while the app is open.
 */
class BadConnectionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        offline = intent.getBooleanExtra("offline", false)
        if (!started) {
            started = true
            System.setProperty("http.keepAlive", "false")
            System.setProperty("https.proxyHost", "127.0.0.1")
            System.setProperty("https.proxyPort", "8899")
            HttpsURLConnection.setDefaultSSLSocketFactory(Cutting(HttpsURLConnection.getDefaultSSLSocketFactory()))
            startActivity(Intent(this, MainActivity::class.java))
        }
        finish()
    }

    private class Cutting(private val real: SSLSocketFactory) : SSLSocketFactory() {
        private fun <T> check(action: () -> T): T = if (offline) throw UnknownHostException("test") else action()
        override fun getDefaultCipherSuites(): Array<String> = real.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = real.supportedCipherSuites
        override fun createSocket(s: Socket, host: String, port: Int, close: Boolean): Socket = check { real.createSocket(s, host, port, close) }
        override fun createSocket(host: String, port: Int): Socket = check { real.createSocket(host, port) }
        override fun createSocket(host: String, port: Int, own: InetAddress, ownPort: Int): Socket = check { real.createSocket(host, port, own, ownPort) }
        override fun createSocket(host: InetAddress, port: Int): Socket = check { real.createSocket(host, port) }
        override fun createSocket(host: InetAddress, port: Int, own: InetAddress, ownPort: Int): Socket = check { real.createSocket(host, port, own, ownPort) }
    }

    companion object {
        private var started = false
        @Volatile private var offline = false
    }
}
