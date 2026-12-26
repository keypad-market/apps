package io.github.djmcc34.mailslot

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.KeyEvent
import android.view.View

/** The screen for the address and the app password. What is typed stays, whatever goes wrong. */
class AccountForm(
    context: Context, private val accounts: Accounts, private val worker: Worker, private val close: (Boolean) -> Unit,
) : Form(context) {
    private var service = Service.GMAIL
    private var busy = false
    private var stopping = false // until Back is let go
    private val address = field(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, R.string.ok_next)
    private val passwordLabel = label(13f, DIM)
    private val password = field(InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, R.string.ok_sign_in)
    private val where = label(14f, Color.WHITE).apply { typeface = Typeface.DEFAULT_BOLD }

    init {
        password.textSizePx(18f)
        content.addView(label(13f, DIM).apply { setText(R.string.address) })
        content.addView(address)
        content.addView(passwordLabel)
        content.addView(password)
        content.addView(status)
        content.addView(label(14f, Color.WHITE).apply { setText(R.string.not_your_password) })
        content.addView(where)
        content.addView(label(14f, Color.WHITE).apply { setText(R.string.password_hint) })
        onOk(address) { password.requestFocus() }
        onOk(password, ::signIn)
        password.onChange(::showCount)
    }

    fun open(service: Service, known: String?) {
        this.service = service
        busy = false
        title.text = context.getString(if (known == null) R.string.add_account else R.string.new_password, service.title)
        val typed = accounts.typed(service)
        address.setText(known ?: typed[0])
        password.setText(if (known == null || known == typed[0]) typed[1] else "")
        where.text = service.passwordPage.replace("/", "/\u200B") // lets the long line break
        status.visibility = View.GONE
        showCount()
        edit(if (address.text.isEmpty()) address else password)
    }

    private fun cleanPassword() = password.text.filterNot { it.isWhitespace() }.toString()

    private fun showCount() {
        passwordLabel.text = context.getString(R.string.app_password, cleanPassword().length)
    }

    fun keepTyped() {
        if (visibility == View.VISIBLE) accounts.saveTyped(service, address.text.toString().trim(), password.text.toString())
    }

    private fun signIn() {
        if (busy) return
        var name = address.text.filterNot { it.isWhitespace() }.toString()
        if (name.isEmpty()) return say(R.string.type_address).also { address.requestFocus() }
        if ('@' !in name) name += "@${service.domain}"
        address.setText(name)
        val secret = cleanPassword()
        if (secret.isEmpty()) return say(R.string.type_password).also { password.requestFocus() }
        keepTyped()
        busy = true
        say(R.string.signing_in)
        worker.disconnect() // so that this password is tried, not an older one
        // The account is only saved once the server has let it in.
        worker.run(Account(0, service, name), secret, { }) { _, error ->
            busy = false
            if (error == null) {
                accounts.saveTyped(service, "", "")
                accounts.save(service, name, secret)
                return@run finish(true)
            }
            val problem = problem(error)
            say(if (problem == Problem.SIGN_IN) R.string.sign_in_failed else problem.text)
            if (problem == Problem.SIGN_IN) explain(error)
        }
    }

    private fun explain(error: Throwable) {
        val causes = context.getString(if (service == Service.YAHOO) R.string.sign_in_help_yahoo else R.string.sign_in_help_gmail)
        val said = oneLine(error.message).take(200)
        showText(context, causes + if (said.isEmpty()) "" else "\n\n" + context.getString(R.string.server_said, said))
    }

    private fun finish(signedIn: Boolean) {
        hideKeyboard()
        close(signedIn)
    }

    override fun leave() {
        keepTyped()
        worker.cancel()
        finish(false)
    }

    /** Back stops the sign-in. The keyboard would take it to erase a letter of the password. */
    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK || !(busy || stopping)) return super.dispatchKeyEventPreIme(event)
        stopping = event.action == KeyEvent.ACTION_DOWN
        if (busy) {
            worker.cancel()
            busy = false
            status.visibility = View.GONE
        }
        return true
    }

    override fun showMenu() {
        val help = if (service == Service.YAHOO) R.string.get_password_yahoo else R.string.get_password_gmail
        choose(listOf(
            R.string.sign_in to ::signIn,
            R.string.cancel to ::leave,
            R.string.help to { showText(context, context.getString(help)) },
        ))
    }
}
