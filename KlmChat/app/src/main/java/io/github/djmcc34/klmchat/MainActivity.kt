package io.github.djmcc34.klmchat

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.confirm
import io.github.djmcc34.shared.tell
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.Executors

private const val ROOM = 400 // pieces that must be free in the conversation for an answer; a longer one may go over the limit
private const val LONGEST_ANSWER = 2500 // pieces, two minutes of writing; KLM ended by itself after 434 to about 1500

class MainActivity : Activity(), ChatView.Keys {
    private lateinit var chat: ChatView
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("state", MODE_PRIVATE) }
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var stopped = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        chat = ChatView(this, this)
        setContentView(chat)

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.setDecorFitsSystemWindows(false) // also: else ChatView isn't told about the keyboard
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE

        chat.field.setText(prefs.getString("text", ""))
        chat.field.setSelection(chat.field.text.length)
        chat.write()
        worker.execute {
            try {
                assets.openFd("model.klm").use { Engine.load(it.parcelFileDescriptor.fd, it.startOffset, it.length) }
            } catch (_: IOException) {
                main.post { if (!isDestroyed) tell(this, getString(R.string.no_model)) }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        prefs.edit().putString("text", chat.field.text.toString()).apply()
    }

    /** Nothing runs while the app is hidden. The conversation stays as long as Android keeps the app. */
    override fun onStop() {
        super.onStop()
        stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        stop()
        worker.shutdown()
    }

    override fun stop() { stopped = true }

    override fun send() {
        val text = chat.field.text.toString().trim()
        if (chat.busy || text.isEmpty()) return
        stopped = false
        chat.ask(text)
        chat.field.setText("")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        worker.execute { answer(text) }
    }

    /** On the worker. Stopped while reading, the message comes back; stopped while writing, the answer ends there. */
    private fun answer(text: String) {
        if (Engine.say(text.toByteArray(), ROOM)) main.post { chat.startOver(text) }
        while (!stopped && Engine.read()) { }
        val unread = stopped
        val bytes = ByteArrayOutputStream()
        var pieces = 0
        if (unread) Engine.undo() else {
            var last = 0L
            while (!stopped && pieces < LONGEST_ANSWER) {
                bytes.write(Engine.next() ?: break)
                pieces++
                val now = SystemClock.uptimeMillis()
                if (now - last < 150) continue // drawing every piece would slow the writing down
                last = now
                val sofar = whole(bytes.toByteArray())
                main.post { chat.showAnswer(sofar) }
            }
        }
        Engine.rest()
        val cut = stopped || pieces == LONGEST_ANSWER
        main.post {
            if (isDestroyed) return@post
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (unread) chat.takeBack(text) else chat.showAnswer(whole(bytes.toByteArray()) + if (cut) " \u2026" else "")
            chat.write()
        }
    }

    override fun back() {
        if (chat.busy) stop() else moveTaskToBack(true) // finishing would end the conversation
    }

    override fun menu() = choose(this, null, buildList {
        fun add(name: Int, action: () -> Unit) = add(getString(name) to action)
        if (!chat.busy && !chat.empty) add(R.string.new_chat) {
            confirm(this@MainActivity, getString(R.string.new_chat_question)) {
                chat.clear()
                worker.execute { Engine.reset() }
            }
        }
        add(R.string.licenses) { tell(this@MainActivity, assets.open("licenses.txt").bufferedReader().use { it.readText() }, getString(R.string.licenses)) }
        add(R.string.help) { tell(this@MainActivity, getString(R.string.help_text), getString(R.string.help)) }
    })
}
