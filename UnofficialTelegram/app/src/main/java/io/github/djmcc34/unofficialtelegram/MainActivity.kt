package io.github.djmcc34.unofficialtelegram

import android.app.Activity
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import org.drinkless.tdlib.TdApi

/** Shows the login, step by step, and then the chats. */
class MainActivity : Activity() {
    private lateinit var login: LoginView
    private lateinit var form: AskForm
    private lateinit var main: MainView
    private lateinit var chats: FrameLayout // main, and its box for writing

    private enum class Page { WELCOME, NUMBER, STEP }

    private var page = Page.WELCOME
    private var step: TdApi.AuthorizationState? = null
    private var number = "+"
    private var wanted = 0L // the chat of a notification, until it can be opened

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        login = LoginView(this, ::useQr, ::useNumber)
        form = AskForm(this, ::formMenu, ::leaveForm)
        main = MainView(this)
        chats = FrameLayout(this).apply {
            for (v in main.parts) addView(v)
        }
        setContentView(FrameLayout(this).apply {
            for (v in listOf(login, form, chats)) {
                v.visibility = View.GONE
                addView(v)
            }
        })
        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE
        Telegram.start(this)
        Notices.resume(this)
        if (savedInstanceState == null) wanted = intent.getLongExtra(CHAT, 0)
        Telegram.listener = ::changed
        Telegram.onFile = main.media::progress
        volumeControlStream = AudioManager.STREAM_MUSIC // also before a voice message plays
        changed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        wanted = intent.getLongExtra(CHAT, 0)
        changed()
    }

    override fun onStart() {
        super.onStart()
        Telegram.show(true)
    }

    override fun onStop() {
        super.onStop()
        main.pause()
        Telegram.show(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (Telegram.listener == ::changed) {
            Telegram.listener = null
            Telegram.onFile = null
        }
        main.media.close()
    }

    private fun changed() {
        val state = Telegram.login
        // Only a new kind of step moves the login on; a fresh QR code or a repeated step doesn't.
        if (page == Page.NUMBER && (state == null || state is TdApi.AuthorizationStateWaitPhoneNumber || startingOver(state))) step = state
        else if (state?.javaClass != step?.javaClass) {
            page = if (state == null || state is TdApi.AuthorizationStateWaitPhoneNumber) Page.WELCOME else Page.STEP
            step = state
            login.status = null
            showPage()
        } else step = state
        login.invalidate()
        form.connectionChanged()
        main.changed()
        val chat = Telegram.chats[wanted]
        if (chat != null && state is TdApi.AuthorizationStateReady) {
            wanted = 0
            main.openNew(chat)
        }
    }

    private fun startingOver(state: TdApi.AuthorizationState) = state is TdApi.AuthorizationStateLoggingOut || state is TdApi.AuthorizationStateClosing ||
        state is TdApi.AuthorizationStateClosed || state is TdApi.AuthorizationStateWaitTdlibParameters

    private fun show(screen: View) {
        if (screen != form) form.hide()
        if (screen != chats) main.leave()
        for (v in listOf(login, form, chats)) v.visibility = if (v == screen) View.VISIBLE else View.GONE
        if (screen != form) screen.requestFocus()
        // The other phone's camera needs a bright screen that stays on.
        val scanning = screen == login && login.scanning
        window.attributes = window.attributes.apply {
            screenBrightness = if (scanning) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        if (scanning) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun showPage() {
        login.scanning = false
        when (page) {
            Page.WELCOME -> show(login)
            Page.NUMBER -> ask(Question(getString(R.string.number), getString(R.string.number_hint), InputType.TYPE_CLASS_PHONE, number, answer = ::sendNumber))
            Page.STEP -> showStep()
        }
    }

    private fun ask(question: Question) {
        show(form)
        form.show(question)
    }

    private fun showStep() {
        when (val s = step) {
            is TdApi.AuthorizationStateReady -> {
                number = "+" // so that it isn't there any more after logging out
                show(chats)
            }
            is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> {
                login.scanning = true
                show(login)
            }
            is TdApi.AuthorizationStateWaitCode -> {
                val type = s.codeInfo.type
                val words = type is TdApi.AuthenticationCodeTypeSmsWord || type is TdApi.AuthenticationCodeTypeSmsPhrase
                val kind = if (words) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS else InputType.TYPE_CLASS_NUMBER
                val length = codeLength(type)
                val label = if (length > 0) getString(R.string.code_length, length) else getString(R.string.code)
                ask(Question(label, codePlace(type), kind) { send(TdApi.CheckAuthenticationCode(it.trim())) })
            }
            is TdApi.AuthorizationStateWaitEmailAddress ->
                ask(Question(getString(R.string.email), getString(R.string.email_hint), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) {
                    send(TdApi.SetAuthenticationEmailAddress(it.trim()))
                })
            is TdApi.AuthorizationStateWaitEmailCode ->
                ask(Question(getString(R.string.code), getString(R.string.email_code_hint, s.codeInfo.emailAddressPattern), InputType.TYPE_CLASS_NUMBER) {
                    send(TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(it.trim())))
                })
            is TdApi.AuthorizationStateWaitPassword -> {
                val hint = if (s.passwordHint.isEmpty()) getString(R.string.password_hint) else getString(R.string.password_your_hint, s.passwordHint)
                // Not trimmed: a password may have spaces.
                ask(Question(getString(R.string.password), hint, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) { send(TdApi.CheckAuthenticationPassword(it)) })
            }
            is TdApi.AuthorizationStateWaitRegistration -> {
                if (BuildConfig.TEST_SERVERS) return ask(Question("Name for this test account", "Test servers only.", InputType.TYPE_CLASS_TEXT) {
                    send(TdApi.RegisterUser(it.trim(), "", true))
                })
                login.status = getString(R.string.no_account)
                show(login)
            }
            is TdApi.AuthorizationStateWaitPremiumPurchase -> {
                login.status = getString(R.string.needs_premium)
                show(login)
            }
            else -> show(login)
        }
    }

    private fun send(request: TdApi.Function<TdApi.Ok>) = Telegram.ask(request) { _, error ->
        if (error != null) form.refused(problem(error))
    }

    private fun useQr() {
        page = Page.STEP
        if (step is TdApi.AuthorizationStateWaitOtherDeviceConfirmation) return showPage()
        login.status = null
        login.scanning = true
        show(login)
        Telegram.ask(TdApi.RequestQrCodeAuthentication(LongArray(0))) { _, error -> if (error != null) login.status = problem(error) }
    }

    private fun useNumber() {
        page = Page.NUMBER
        if (step is TdApi.AuthorizationStateWaitOtherDeviceConfirmation) Telegram.startOver()
        showPage()
    }

    private fun sendNumber(typed: String) {
        val clean = phoneNumber(typed) ?: return form.refused(getString(R.string.number_hint))
        // Telegram allows only a few codes a day, so going back and forth doesn't ask for a new one.
        val waiting = (step as? TdApi.AuthorizationStateWaitCode)?.codeInfo?.phoneNumber
        if (clean == number && waiting != null && phoneNumber(waiting) == clean) {
            page = Page.STEP
            return showPage()
        }
        number = clean
        val before = step
        Telegram.ask(TdApi.SetAuthenticationPhoneNumber(clean, null)) { _, error ->
            if (error != null) form.refused(problem(error)) else if (step?.javaClass == before?.javaClass) {
                page = Page.STEP
                showPage()
            }
        }
    }

    private fun leaveForm() {
        val code = step is TdApi.AuthorizationStateWaitCode || step is TdApi.AuthorizationStateWaitEmailCode || step is TdApi.AuthorizationStateWaitEmailAddress
        page = if (page == Page.STEP && code) Page.NUMBER else Page.WELCOME
        showPage()
    }

    private fun formMenu() = showMenu(this, buildList {
        val next = (step as? TdApi.AuthorizationStateWaitCode)?.codeInfo?.nextType
        if (page == Page.STEP && next != null) add(R.string.other_way to {
            Telegram.ask(TdApi.ResendAuthenticationCode(TdApi.ResendCodeReasonUserRequest())) { _, error ->
                if (error != null) form.refused(problem(error)) else showPage()
            }
        })
        add(R.string.use_qr to ::useQr)
        add(R.string.cancel to {
            page = Page.WELCOME
            showPage()
        })
        add(R.string.help to { showText(this@MainActivity, getString(R.string.login_help)) })
    })
}
