package io.github.djmcc34.unofficialtelegram

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.util.Locale
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

private const val CACHE = 100_000_000L // bytes of photos and voice messages

/** The one connection to TDLib. Everything here runs on the main thread. */
object Telegram {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var context: Context
    private var client: Client? = null
    private var demo: Demo? = null
    var visible = false
        private set
    private var moreChats = true
    private var loadingChats = false

    var chats = Chats()
        private set
    var login: TdApi.AuthorizationState? = null
        private set
    var connection: TdApi.ConnectionState? = null
        private set
    var history: History? = null
        private set
    var loadingHistory = false
        private set

    /** Why TDLib couldn't start. */
    var failure: String? = null
        private set
    /** True after a logout, until the next login. */
    var loggedOut = false
        private set

    /** Called after every change. */
    var listener: (() -> Unit)? = null

    /** Called while a file is being downloaded. */
    var onFile: ((TdApi.File) -> Unit)? = null

    val ready get() = login is TdApi.AuthorizationStateReady
    val allChatsLoaded get() = !moreChats

    // === SECTION: Starting and stopping ===

    fun start(context: Context) {
        if (client != null || demo != null) return
        this.context = context.applicationContext
        // TDLib's own log could name people and chats.
        if (!BuildConfig.DEMO) Client.execute(TdApi.SetLogStream(TdApi.LogStreamEmpty()))
        connect()
        val manager = context.getSystemService(ConnectivityManager::class.java)
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val now = if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) TdApi.NetworkTypeMobile() else TdApi.NetworkTypeWiFi()
                main.post { networkIs(now, network) }
            }
            override fun onLost(network: Network) {
                main.post { networkIs(TdApi.NetworkTypeNone(), null) }
            }
        })
    }

    private var network: TdApi.NetworkType = TdApi.NetworkTypeNone()
    private var networkId: Network? = null

    private fun networkIs(type: TdApi.NetworkType, id: Network?) {
        // Android repeats itself when only the signal changes. Telling TDLib each time would break its connections.
        if (type.javaClass == network.javaClass && id == networkId) return
        network = type
        networkId = id
        if (wanted) ask(TdApi.SetNetworkType(type))
    }

    private val sending = HashSet<Long>() // written here, and not at Telegram yet
    private var waits = 0

    /** Closes the connection, but gives messages that are being sent a minute first. */
    private val rest: Runnable = object : Runnable {
        override fun run() {
            if (wanted) return
            if (sending.isEmpty() || --waits <= 0) ask(TdApi.SetNetworkType(TdApi.NetworkTypeNone())) else main.postDelayed(this, 5000)
        }
    }

    /** Whether the connection should be open now. */
    private val wanted get() = visible || checking != null || Notices.every(context) == ALWAYS

    /** Unless notifications are on, nothing goes over the network while the app isn't on the screen. Others see that you are away. */
    fun show(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        if (login != null) tellVisible()
        history?.let { ask(if (visible) TdApi.OpenChat(it.chatId) else TdApi.CloseChat(it.chatId)) }
    }

    private fun tellVisible() {
        main.removeCallbacks(rest)
        if (wanted) ask(TdApi.SetNetworkType(network))
        ask(TdApi.SetOption("online", TdApi.OptionValueBoolean(visible)))
        // A few seconds later, so that the last read marks and "offline" still get out.
        waits = 12
        if (!wanted) main.postDelayed(rest, 5000)
    }

    /** Notifications were turned on or off, or another time was chosen. */
    fun noticesChanged() {
        if (login == null) return
        ask(TdApi.SetOption("notification_group_count_max", TdApi.OptionValueInteger(if (Notices.every(context) == 0) 0 else 25)))
        tellVisible()
    }

    private var checking: (() -> Unit)? = null
    private var pending = false // TDLib is still fetching or holding back notifications
    private val checked = Runnable { endCheck() }
    private val tooLong = Runnable { endCheck() }
    private val noNetwork = Runnable { if (network is TdApi.NetworkTypeNone) endCheck() }

    /**
     * Opens the connection until the new messages are here. [done] is called within 45 seconds: Android allows a minute, and TDLib holds a
     * message back for half a minute while you use Telegram elsewhere.
     */
    fun check(done: () -> Unit) {
        if (visible || checking != null) return done()
        if (Notices.every(context) == ALWAYS) {
            // TDLib's timers stand still while the phone sleeps. Any request makes it look at the clock, and it sends the sign of life that is due.
            ask(TdApi.GetOption("version"))
            main.postDelayed(done, 3000)
            return
        }
        checking = done
        main.postDelayed(tooLong, 45_000)
        main.postDelayed(noNetwork, 5000)
        if (login != null) tellVisible()
        settle()
    }

    /** Three seconds of silence on a working connection are the end of a check. */
    private fun settle() {
        if (checking == null) return
        main.removeCallbacks(checked)
        if (login is TdApi.AuthorizationStateWaitPhoneNumber) endCheck()
        else if (ready && connection is TdApi.ConnectionStateReady && !pending) main.postDelayed(checked, 3000)
    }

    private fun endCheck() {
        val done = checking ?: return
        checking = null
        for (r in listOf(checked, tooLong, noNetwork)) main.removeCallbacks(r)
        waits = 12
        rest.run()
        done()
    }

    private fun connect() {
        chats = Chats()
        history = null
        sending.clear()
        moreChats = true
        loadingChats = false
        pending = false
        if (BuildConfig.DEMO) {
            demo = Demo(context, ::apply)
            return
        }
        lateinit var mine: Client
        val failed = Client.ExceptionHandler { Log.e("Telegram", "In a TDLib handler", it) }
        mine = Client.create({ update -> main.post { if (client === mine) apply(update) } }, failed, failed)
        client = mine
    }

    private fun folders() = listOf(context.filesDir.resolve("td"), context.cacheDir.resolve("td"))

    private fun setUp() {
        val key = Vault.open(context) ?: run {
            folders().forEach(File::deleteRecursively)
            Vault.make(context)
        }
        val (database, files) = folders()
        ask(TdApi.SetTdlibParameters().apply {
            useTestDc = BuildConfig.TEST_SERVERS
            databaseDirectory = database.path
            filesDirectory = files.path
            databaseEncryptionKey = key
            useFileDatabase = true
            useChatInfoDatabase = true
            useMessageDatabase = true
            apiId = BuildConfig.API_ID
            apiHash = BuildConfig.API_HASH
            systemLanguageCode = Locale.getDefault().toLanguageTag()
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
            systemVersion = "Android ${Build.VERSION.RELEASE}"
            applicationVersion = BuildConfig.VERSION_NAME
        }) { _, error ->
            failure = error?.message
            listener?.invoke()
        }
        ask(TdApi.SetOption("disable_animated_emoji", TdApi.OptionValueBoolean(true))) // plain text instead
        ask(TdApi.SetOption("message_unload_delay", TdApi.OptionValueInteger(60))) // the phone has little memory
        noticesChanged()
    }

    /** Sends a request. [done] gets the answer or the error, unless you have logged out since. */
    fun <T : TdApi.Object> ask(request: TdApi.Function<T>, done: (T?, TdApi.Error?) -> Unit = { _, _ -> }) {
        @Suppress("UNCHECKED_CAST")
        fun give(answer: TdApi.Object) = if (answer is TdApi.Error) done(null, answer) else done(answer as T, null)
        demo?.let { d ->
            if (request is TdApi.DownloadFile) return d.download(request.fileId) { if (demo === d) give(it) }
            val answer = d.answer(request)
            main.postDelayed({ if (demo === d) give(answer) }, 30)
            return
        }
        val mine = client ?: return
        mine.send(request) { answer -> main.post { if (client === mine) give(answer) } }
    }

    // === SECTION: What TDLib tells ===

    private fun apply(update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateAuthorizationState -> {
                val before = login
                login = update.authorizationState
                when (login) {
                    is TdApi.AuthorizationStateWaitTdlibParameters -> setUp()
                    is TdApi.AuthorizationStateReady -> {
                        loggedOut = false
                        loadChats()
                    }
                    is TdApi.AuthorizationStateLoggingOut, is TdApi.AuthorizationStateClosing -> if (before is TdApi.AuthorizationStateReady) loggedOut = true
                    is TdApi.AuthorizationStateClosed -> {
                        // Only a logout or starting over closes it. TDLib has emptied its database, but nothing at all should stay.
                        folders().forEach(File::deleteRecursively)
                        Vault.forget(context)
                        Notices.forget(context)
                        connect()
                    }
                }
            }
            is TdApi.UpdateConnectionState -> connection = update.state
            is TdApi.UpdateHavePendingNotifications -> pending = update.haveDelayedNotifications || update.haveUnreceivedNotifications
            is TdApi.UpdateActiveNotifications, is TdApi.UpdateNotification, is TdApi.UpdateNotificationGroup -> Notices.apply(context, update)
            is TdApi.UpdateFile -> onFile?.invoke(update.file)
            else -> {
                when (update) {
                    is TdApi.UpdateNewMessage -> if (update.message.sendingState is TdApi.MessageSendingStatePending) sending += update.message.id
                    is TdApi.UpdateMessageSendSucceeded -> sending -= update.oldMessageId
                    is TdApi.UpdateMessageSendFailed -> sending -= update.oldMessageId
                    is TdApi.UpdateDeleteMessages -> if (update.isPermanent) sending -= update.messageIds.toSet()
                }
                chats.apply(update)
                history?.apply(update)
            }
        }
        settle()
        listener?.invoke()
    }

    // === SECTION: Chats and messages ===

    fun loadChats() {
        if (loadingChats || !moreChats) return
        loadingChats = true
        ask(TdApi.LoadChats(TdApi.ChatListMain(), 30)) { _, error ->
            loadingChats = false
            if (error?.code == 404) moreChats = false
            listener?.invoke()
        }
    }

    /** Opens a chat at the message [at], else at the first unread message, else at the end. */
    fun open(chat: TdApi.Chat, at: Long = 0) {
        val opened = History(chat.id)
        history = opened
        loadingHistory = false
        ask(TdApi.OpenChat(chat.id))
        if (at != 0L) load(at, -20)
        else if (chat.unreadCount > 0 && chat.lastReadInboxMessageId != 0L) load(chat.lastReadInboxMessageId, -30) else load(0, 0)
    }

    fun closeChat() {
        history?.let { ask(TdApi.CloseChat(it.chatId)) }
        history = null
    }

    /** Loads the open chat again, around the message [at] or from its end. */
    fun jump(at: Long = 0) {
        history = History((history ?: return).chatId)
        loadingHistory = false
        load(at, if (at == 0L) 0 else -20)
    }

    fun older() {
        val h = history ?: return
        if (!h.atStart && h.messages.isNotEmpty()) load(h.messages.first().id, 0)
    }

    fun newer() {
        val h = history ?: return
        if (!h.atEnd && h.messages.isNotEmpty()) load(h.messages.last().id, -39)
    }

    private fun load(from: Long, offset: Int) {
        val mine = history ?: return
        if (loadingHistory) return
        loadingHistory = true
        ask(TdApi.GetChatHistory(mine.chatId, from, offset, 40, false)) { found, _ ->
            if (history !== mine) return@ask
            loadingHistory = false
            if (found != null) {
                val added = mine.add(found.messages.filterNotNull())
                val last = chats[mine.chatId]?.lastMessage?.id ?: 0
                if (from == 0L || offset < 0 && added == 0 || mine.messages.isNotEmpty() && mine.messages.last().id >= last) mine.atEnd = true
                if (offset == 0 && added == 0) mine.atStart = true
            }
            listener?.invoke()
        }
    }

    /** These messages are on the screen now, so they are read. */
    fun seen(ids: LongArray) {
        val h = history ?: return
        if (visible) ask(TdApi.ViewMessages(h.chatId, ids, TdApi.MessageSourceChatHistory(), false))
    }

    // === SECTION: Files ===

    /** Gets a file and tells where it is, or what went wrong. */
    fun download(file: Int, done: (path: String?, error: String?) -> Unit) = ask(TdApi.DownloadFile(file, 32, 0, 0, true)) { found, error ->
        val path = found?.local?.takeIf { it.isDownloadingCompleted }?.path
        done(path, if (path == null) error?.let(::problem) ?: "The download stopped." else null)
        if (path != null) ask(TdApi.GetStorageStatisticsFast()) { space, _ ->
            // Down to three quarters, so that this isn't needed for every file.
            if (space != null && space.filesSize > CACHE) clear(CACHE * 3 / 4)
        }
    }

    /** Deletes the files that weren't looked at for the longest time, until only [keep] bytes are left. They can be downloaded again. */
    fun clear(keep: Long, done: (TdApi.Error?) -> Unit = {}) =
        ask(TdApi.OptimizeStorage(keep, if (keep == 0L) 0 else Int.MAX_VALUE, if (keep == 0L) 0 else Int.MAX_VALUE, 0, null, null, null, false, 0)) { _, error -> done(error) }

    /** Ends the login at Telegram and empties the phone. Without a connection only the phone can be emptied. */
    fun logOut() {
        ask(if (connection is TdApi.ConnectionStateReady) TdApi.LogOut() else TdApi.Destroy())
    }

    /** Forgets a login that isn't finished. TDLib takes no phone number any more once it has made a QR code. */
    fun startOver() = ask(TdApi.Destroy())
}
