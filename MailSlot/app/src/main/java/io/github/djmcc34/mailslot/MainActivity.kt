package io.github.djmcc34.mailslot

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout

class MainActivity : Activity() {
    private lateinit var view: MainView
    private lateinit var form: AccountForm
    private lateinit var compose: ComposeForm
    private lateinit var search: SearchForm
    private lateinit var pdf: PdfForm
    private lateinit var accounts: Accounts
    private lateinit var outbox: Outbox
    private val worker = Worker()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        beForgiving()
        accounts = Accounts(this)
        val check = Check(this)
        check.resume()
        outbox = Outbox.get(this)
        view = MainView(this, accounts, worker, outbox, check, { service, address ->
            show(form)
            form.open(service, address)
        }, { draft ->
            show(compose)
            compose.open(draft)
        }, { folder ->
            show(search)
            search.open(folder)
        }, { file, name ->
            show(pdf)
            pdf.open(file, name)
        })
        form = AccountForm(this, accounts, worker) { signedIn ->
            show(view)
            if (signedIn) view.accountChanged(refresh = true)
        }
        compose = ComposeForm(this, accounts, outbox, ::pickFile) { sending ->
            show(view)
            view.written(sending)
        }
        search = SearchForm(this) { words ->
            show(view)
            if (words != null) view.search(words)
        }
        pdf = PdfForm(this) { show(view) }
        setContentView(FrameLayout(this).apply {
            addView(view)
            addView(form)
            addView(compose)
            addView(search)
            addView(pdf)
        })
        show(view)
        // Android closed the app while a file was being chosen. Go on with the same message.
        savedInstanceState?.getLong(DRAFT)?.let(outbox.drafts::get)?.let {
            show(compose)
            compose.open(it)
        }
        openAccount(intent)
        outbox.listener = view::sent

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE
    }

    private fun show(screen: View) {
        for (v in listOf(view, form, compose, search, pdf)) v.visibility = if (v == screen) View.VISIBLE else View.GONE
        if (screen == view) view.requestFocus()
    }

    /** From a notice about new mail. What is being typed stays on the screen. */
    private fun openAccount(intent: Intent) {
        val account = accounts.all.firstOrNull { it.id == intent.getIntExtra(ACCOUNT, 0) } ?: return
        if (view.visibility != View.VISIBLE) return
        accounts.current = account
        view.accountChanged(refresh = false)
    }

    /** The phone's gallery, file manager or recorder gives one file, so this app needs no permission for the others. */
    private fun pickFile() {
        val get = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
        // Without createChooser, Android offers "Always", and then the other apps can't be chosen anymore.
        startActivityForResult(Intent.createChooser(get, getString(R.string.attach)), 0)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        compose.picked(data?.data.takeIf { resultCode == RESULT_OK })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        compose.picking?.let { outState.putLong(DRAFT, it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openAccount(intent)
    }

    override fun onStart() {
        super.onStart()
        visible = true
        view.shown()
    }

    override fun onStop() {
        super.onStop()
        visible = false
        form.keepTyped()
        compose.save()
        worker.disconnect() // after the job that is running now
    }

    override fun onDestroy() {
        super.onDestroy()
        pdf.stop()
        if (outbox.listener == view::sent) outbox.listener = null
    }

    companion object {
        private const val DRAFT = "draft"

        /** The timed check leaves the mail alone while the app is on the screen. */
        @Volatile var visible = false
            private set
    }
}
