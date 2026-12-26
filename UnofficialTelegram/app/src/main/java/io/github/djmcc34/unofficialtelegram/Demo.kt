package io.github.djmcc34.unofficialtelegram

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.drinkless.tdlib.TdApi

/**
 * Plays TDLib with made-up chats, without any connection. Only in the copy made with -Pcopy=demo; other builds leave it out.
 * The code is 12345, the password is "demo".
 */
class Demo(private val context: Context, private val tell: (TdApi.Object) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val now = (System.currentTimeMillis() / 1000).toInt()
    private val chats = LinkedHashMap<Long, TdApi.Chat>()
    private val messages = HashMap<Long, ArrayList<TdApi.Message>>()
    private var order = 1000L
    private var hidden = 0
    private var closed = false
    private var online = false
    private var top = 5000L
    private val files = HashMap<Int, String>() // the assets that play the files
    private var away = false
    private val told = HashMap<Long, IntArray>() // the notifications of each chat
    private val folder = context.cacheDir.resolve("td/demo")

    init {
        main.post { state(TdApi.AuthorizationStateWaitTdlibParameters()) }
    }

    private fun state(s: TdApi.AuthorizationState) = tell(TdApi.UpdateAuthorizationState(s))
    private fun later(ms: Long, action: () -> Unit) = main.postDelayed({ if (!closed) action() }, ms)

    fun answer(request: TdApi.Function<*>): TdApi.Object {
        when (request) {
            // With notifications on it is logged in already, to try a check after Android has stopped the app.
            is TdApi.SetTdlibParameters -> later(100) { if (Notices.every(context) == 0) state(TdApi.AuthorizationStateWaitPhoneNumber()) else { fill(); state(TdApi.AuthorizationStateReady()) } }
            is TdApi.SetOption -> if (request.name == "online") {
                away = !(request.value as TdApi.OptionValueBoolean).value
                if (away && Notices.every(context) != 0) later(2000) { if (online && away) news() } // an open connection, or a check
            }
            is TdApi.SetNetworkType -> later(50) {
                online = request.type !is TdApi.NetworkTypeNone
                Log.e("Demo", "network ${request.type.javaClass.simpleName}")
                tell(TdApi.UpdateConnectionState(if (request.type is TdApi.NetworkTypeNone) TdApi.ConnectionStateWaitingForNetwork() else TdApi.ConnectionStateReady()))
            }
            is TdApi.RequestQrCodeAuthentication -> {
                later(100) { state(TdApi.AuthorizationStateWaitOtherDeviceConfirmation("tg://login?token=This_is_a_demo_and_not_a_login_code_00000000001")) }
                later(8000) { if (Telegram.login is TdApi.AuthorizationStateWaitOtherDeviceConfirmation)
                    state(TdApi.AuthorizationStateWaitOtherDeviceConfirmation("tg://login?token=This_is_a_demo_and_not_a_login_code_00000000002")) }
            }
            is TdApi.SetAuthenticationPhoneNumber -> {
                if (Telegram.login is TdApi.AuthorizationStateWaitOtherDeviceConfirmation) return TdApi.Error(400, "Call to setAuthenticationPhoneNumber unexpected")
                later(50) { state(TdApi.AuthorizationStateWaitCode(TdApi.AuthenticationCodeInfo(request.phoneNumber, TdApi.AuthenticationCodeTypeTelegramMessage(5), null, 0))) }
            }
            is TdApi.CheckAuthenticationCode ->
                if (request.code != "12345") return TdApi.Error(400, "PHONE_CODE_INVALID") else later(50) { state(TdApi.AuthorizationStateWaitPassword("four letters", false, false, "")) }
            is TdApi.CheckAuthenticationPassword ->
                if (request.password != "demo") return TdApi.Error(400, "PASSWORD_HASH_INVALID") else later(50) { fill(); state(TdApi.AuthorizationStateReady()) }
            is TdApi.LoadChats -> if (hidden >= chats.size) return TdApi.Error(404, "Not Found") else {
                for (c in chats.values.drop(hidden).take(20)) tell(TdApi.UpdateChatPosition(c.id, TdApi.ChatPosition(TdApi.ChatListMain(), --order, false, null)))
                hidden += 20
            }
            is TdApi.OpenChat -> if (request.chatId == CLUB) later(5000) { arrive(CLUB, SAM, text("I can also bring the red one.")) }
            is TdApi.GetChatHistory -> return history(request)
            is TdApi.ViewMessages -> {
                told.remove(request.chatId)?.let { tell(TdApi.UpdateNotificationGroup(-request.chatId.toInt() + 10, TdApi.NotificationGroupTypeMessages(), request.chatId, request.chatId, 0, 0, emptyArray(), it)) }
                val chat = chats.getValue(request.chatId)
                val last = request.messageIds.maxOrNull() ?: 0
                if (last > chat.lastReadInboxMessageId) {
                    val left = messages.getValue(chat.id).count { it.id > last && !it.isOutgoing }
                    later(20) { tell(TdApi.UpdateChatReadInbox(chat.id, last, left)) }
                }
            }
            is TdApi.SendChatAction -> Log.e("Demo", "typing ${request.action != null}")
            is TdApi.SetChatDraftMessage -> later(20) { tell(TdApi.UpdateChatDraftMessage(request.chatId, request.draftMessage, chats.getValue(request.chatId).positions)) }
            is TdApi.SendMessage -> {
                val words = (request.inputMessageContent as TdApi.InputMessageText).text
                if (words.text.length > 4096) return TdApi.Error(400, "Message is too long")
                later(20) { tell(TdApi.UpdateChatDraftMessage(request.chatId, null, chats.getValue(request.chatId).positions)) }
                return send(request.chatId, words.text, request.replyTo as? TdApi.InputMessageReplyToMessage)
            }
            is TdApi.ResendMessages -> {
                val old = messages.getValue(request.chatId).first { it.id == request.messageIds[0] }
                remove(request.chatId, request.messageIds)
                return TdApi.Messages(1, arrayOf(send(request.chatId, (old.content as TdApi.MessageText).text.text.replace("fail", "try"), null)))
            }
            is TdApi.GetMessage -> return messages.getValue(request.chatId).firstOrNull { it.id == request.messageId } ?: TdApi.Error(404, "Not Found")
            is TdApi.GetMessageProperties -> {
                val m = messages.getValue(request.chatId).first { it.id == request.messageId }
                val large = chats.getValue(request.chatId).type is TdApi.ChatTypeSupergroup
                return TdApi.MessageProperties().apply {
                    canBeReplied = m.sendingState == null
                    canBeDeletedOnlyForSelf = !large
                    canBeDeletedForAllUsers = m.isOutgoing && m.sendingState == null && request.chatId != ME
                }
            }
            is TdApi.SearchChats -> return TdApi.Chats(0, chats.values.filter { request.query.lowercase() in it.title.lowercase() }.map { it.id }.toLongArray())
            is TdApi.SearchMessages -> {
                val all = chats.keys.flatMap { find(it, request.query) }.sortedByDescending { it.date }
                val from = request.offset.toIntOrNull() ?: 0
                val page = all.drop(from).take(20)
                return TdApi.FoundMessages(all.size, page.toTypedArray(), if (from + 20 < all.size) "${from + 20}" else "")
            }
            is TdApi.SearchChatMessages -> {
                val all = find(request.chatId, request.query).filter { request.fromMessageId == 0L || it.id < request.fromMessageId }
                val page = all.take(20)
                return TdApi.FoundChatMessages(all.size, page.toTypedArray(), if (all.size > 20) page.last().id else 0)
            }
            is TdApi.GetStorageStatisticsFast -> return TdApi.StorageStatisticsFast().apply {
                filesSize = folder.listFiles().orEmpty().sumOf { it.length() }
                databaseSize = 1_234_567
            }
            is TdApi.OptimizeStorage -> {
                folder.deleteRecursively()
                return TdApi.StorageStatistics(0, 0, emptyArray())
            }
            is TdApi.GetMessageAvailableReactions -> {
                fun some(vararg emojis: String) = emojis.map { TdApi.AvailableReaction(TdApi.ReactionTypeEmoji(it), it == "💎") }.toTypedArray()
                return if (request.chatId == ME) TdApi.AvailableReactions(some(), some(), some(), false, true, null)
                else TdApi.AvailableReactions(some("❤", "👍", "👎", "😁", "💎", "🔥", "🎉"), some(), some("👍", "😢", "🤔", "🙏", "👏"), false, false, null)
            }
            is TdApi.AddMessageReaction -> react(request.chatId, request.messageId, (request.reactionType as TdApi.ReactionTypeEmoji).emoji)
            is TdApi.RemoveMessageReaction -> react(request.chatId, request.messageId, null)
            is TdApi.DeleteMessages -> later(50) { remove(request.chatId, request.messageIds) }
            is TdApi.LogOut, is TdApi.Destroy -> {
                later(50) { state(TdApi.AuthorizationStateLoggingOut()) }
                later(400) {
                    closed = true
                    state(TdApi.AuthorizationStateClosed())
                }
            }
        }
        return TdApi.Ok()
    }

    /** A message with "fail" in it isn't sent. Without a network it waits. */
    private fun send(chat: Long, words: String, reply: TdApi.InputMessageReplyToMessage?): TdApi.Message {
        val m = message(chat, ME, text(words), 0)
        m.sendingState = TdApi.MessageSendingStatePending()
        if (reply != null) m.replyTo = TdApi.MessageReplyToMessage().apply { chatId = chat; messageId = reply.messageId }
        tell(TdApi.UpdateNewMessage(m))
        last(chat)
        fun finish() { later(if ("slow" in words) 8000 else 1500) {
            if (!online) return@later finish()
            val list = messages.getValue(chat)
            if (!list.remove(m)) return@later
            val done = message(chat, ME, m.content, 0)
            done.replyTo = m.replyTo
            if ("fail" in words) {
                done.sendingState = TdApi.MessageSendingStateFailed().apply { error = TdApi.Error(400, "Too Many Requests: retry after 30"); canRetry = true }
                tell(TdApi.UpdateMessageSendFailed(done, m.id, TdApi.Error(400, "Too Many Requests: retry after 30")))
            } else tell(TdApi.UpdateMessageSendSucceeded(done, m.id))
            Log.e("Demo", "sent")
            last(chat)
        } }
        finish()
        return m
    }

    private fun reaction(type: TdApi.ReactionType, count: Int, mine: Boolean, vararg who: Long) =
        TdApi.MessageReaction(type, count, mine, null, who.map { TdApi.MessageSenderUser(it) }.toTypedArray())

    private fun info(reactions: List<TdApi.MessageReaction>) = TdApi.MessageInteractionInfo(0, 0, null, TdApi.MessageReactions(reactions.toTypedArray(), false, null, false))

    /** One reaction for each person, like without Premium. */
    private fun react(chat: Long, id: Long, emoji: String?) = later(50) {
        val m = messages.getValue(chat).first { it.id == id }
        val others = m.interactionInfo?.reactions?.reactions.orEmpty().mapNotNull {
            if (!it.isChosen) it else if (it.totalCount == 1) null else reaction(it.type, it.totalCount - 1, false, ROSA)
        }
        val same = others.firstOrNull { (it.type as? TdApi.ReactionTypeEmoji)?.emoji == emoji }
        val new = if (emoji == null) others else others - setOfNotNull(same) + reaction(TdApi.ReactionTypeEmoji(emoji), (same?.totalCount ?: 0) + 1, true, ME)
        tell(TdApi.UpdateMessageInteractionInfo(chat, id, info(new)))
    }

    private fun last(chat: Long) =
        tell(TdApi.UpdateChatLastMessage(chat, messages.getValue(chat).lastOrNull(), arrayOf(TdApi.ChatPosition(TdApi.ChatListMain(), ++top, false, null))))

    private fun remove(chat: Long, ids: LongArray) {
        messages.getValue(chat).removeAll { it.id in ids }
        tell(TdApi.UpdateDeleteMessages(chat, ids, true, false))
        last(chat)
    }

    /** Like DownloadFile, which answers at the end: about two seconds with news in between. "broken" can't be downloaded. */
    fun download(id: Int, done: (TdApi.Object) -> Unit) {
        val name = files.getValue(id)
        if (name == "broken") return Unit.also { later(500) { done(TdApi.Error(400, "FILE_REFERENCE_EXPIRED")) } }
        val file = folder.resolve(name)
        val bytes = context.assets.open(name).use { it.readBytes() }
        fun state(part: Int) = TdApi.File(id, bytes.size.toLong(), bytes.size.toLong(), TdApi.LocalFile().apply {
            path = file.path
            downloadedSize = bytes.size.toLong() * part / 4
            isDownloadingCompleted = part == 4
        }, TdApi.RemoteFile())
        if (file.exists()) return done(state(4))
        for (part in 1..3) later(500L * part) { tell(TdApi.UpdateFile(state(part))) }
        later(2000) {
            folder.mkdirs()
            file.writeBytes(bytes)
            done(state(4))
        }
    }

    private fun file(name: String): TdApi.File {
        val id = files.size + 1
        files[id] = name
        val size = if (name == "broken") 1000L else context.assets.open(name).use { it.available().toLong() }
        return TdApi.File(id, size, size, TdApi.LocalFile(), TdApi.RemoteFile())
    }

    private fun find(chat: Long, words: String) = messages[chat].orEmpty().filter { m ->
        val text = when (val c = m.content) {
            is TdApi.MessageText -> c.text.text
            is TdApi.MessagePhoto -> c.caption.text
            else -> ""
        }
        words.lowercase() in text.lowercase()
    }.asReversed()

    /** Like TDLib: newest first, and often fewer than asked for. */
    private fun history(r: TdApi.GetChatHistory): TdApi.Messages {
        val all = messages.getValue(r.chatId)
        val from = if (r.fromMessageId == 0L) all.size else all.indexOfFirst { it.id >= r.fromMessageId }.let { if (it < 0) all.size else it }
        val end = minOf(all.size, from + if (r.offset < 0) 1 - r.offset else 0)
        val found = all.subList(maxOf(0, end - minOf(r.limit, if (r.offset < 0) r.limit else 17)), end).asReversed()
        return TdApi.Messages(all.size, found.toTypedArray())
    }

    private fun words(s: String) = TdApi.FormattedText(s, emptyArray())
    private fun text(s: String) = TdApi.MessageText(words(s), null, null)

    private fun person(id: Long, first: String, last: String, type: TdApi.UserType = TdApi.UserTypeRegular()) = tell(TdApi.UpdateUser(TdApi.User().apply {
        this.id = id
        firstName = first
        lastName = last
        this.type = type
        status = if (id == ROSA) TdApi.UserStatusOnline(now + 3600) else TdApi.UserStatusRecently()
    }))

    private fun message(chat: Long, sender: Long, content: TdApi.MessageContent, minutesAgo: Int) = TdApi.Message().apply {
        val list = messages.getOrPut(chat) { ArrayList() }
        id = (list.lastOrNull()?.id ?: 0) + 1048576L
        chatId = chat
        senderId = TdApi.MessageSenderUser(sender)
        isOutgoing = sender == ME
        date = now - minutesAgo * 60
        this.content = content
        list += this
    }

    /** One message from a person and one from a group, which is silent. */
    private fun news() {
        Log.e("Demo", "news")
        for ((chat, sender, words) in listOf(Triple(ROSA, ROSA, "Did you find the pie?"), Triple(CLUB, MIA, "See you on Friday."))) {
            arrive(chat, sender, text(words))
            val id = (told.values.maxOfOrNull { it.max() } ?: 0) + 1
            told[chat] = (told[chat] ?: IntArray(0)) + id
            tell(TdApi.UpdateNotificationGroup(-chat.toInt() + 10, TdApi.NotificationGroupTypeMessages(), chat, chat, -1, told.getValue(chat).size,
                arrayOf(TdApi.Notification(id, (System.currentTimeMillis() / 1000).toInt(), chat == CLUB, TdApi.NotificationTypeNewMessage(messages.getValue(chat).last(), true))), IntArray(0)))
        }
    }

    private fun arrive(chat: Long, sender: Long, content: TdApi.MessageContent) {
        val m = message(chat, sender, content, 0)
        tell(TdApi.UpdateNewMessage(m))
        last(chat)
        tell(TdApi.UpdateChatReadInbox(chat, chats.getValue(chat).lastReadInboxMessageId, chats.getValue(chat).unreadCount + 1))
    }

    private fun chat(id: Long, title: String, type: TdApi.ChatType, unread: Int = 0) {
        val list = messages.getOrPut(id) { ArrayList() }
        val chat = TdApi.Chat().apply {
            this.id = id
            this.title = title
            this.type = type
            positions = emptyArray()
            lastMessage = list.lastOrNull()
            unreadCount = unread
            lastReadInboxMessageId = list.getOrNull(list.size - unread - 1)?.id ?: 0
            lastReadOutboxMessageId = list.getOrNull(list.size - 3)?.id ?: 0
        }
        chats[id] = chat
        tell(TdApi.UpdateNewChat(chat))
    }

    private fun photo(caption: String, secret: Boolean = false) = TdApi.MessagePhoto(TdApi.Photo().apply {
        sizes = if (caption == "Broken") arrayOf(TdApi.PhotoSize("m", file("broken"), 320, 240, IntArray(0)))
        else arrayOf(TdApi.PhotoSize("m", file("small.jpg"), 320, 240, IntArray(0)), TdApi.PhotoSize("y", file("large.jpg"), 1280, 960, IntArray(0)))
    }, null, words(caption), false, false, secret)

    private fun fill() {
        tell(TdApi.UpdateOption("my_id", TdApi.OptionValueInteger(ME)))
        person(ME, "Me", "")
        message(ME, ME, text("Shoe size 42"), 60 * 24 * 3)
        person(ROSA, "Aunt", "Rosa")
        person(SAM, "Sam", "Okafor")
        person(MIA, "Mia", "Chen")
        person(BOT, "Weather bot", "", TdApi.UserTypeBot())
        message(ROSA, ROSA, text("Lunch is at noon on Sunday."), 60 * 30)
        message(ROSA, ME, text("I'll be there!"), 60 * 29)
        message(ROSA, ROSA, TdApi.MessageSticker(TdApi.Sticker().apply { emoji = "🥧" }, false), 60 * 28)
        message(ROSA, ROSA, TdApi.MessageCall(1, false, TdApi.CallDiscardReasonHungUp(), 125), 60 * 27)
        message(ROSA, ROSA, text("Can you bring the pie?"), 12)
        chat(ROSA, "Aunt Rosa", TdApi.ChatTypePrivate(ROSA), unread = 1)
        message(CLUB, MIA, TdApi.MessageBasicGroupChatCreate("Book club", longArrayOf(SAM, ME)), 60 * 80)
        message(CLUB, MIA, text("Who picks the next book?"), 60 * 50)
        message(CLUB, SAM, photo("My shelf. Any of these?"), 60 * 49)
        val blue = message(CLUB, ME, text("The blue one!"), 60 * 48)
        blue.interactionInfo = info(listOf(reaction(TdApi.ReactionTypeEmoji("❤"), 1, false, MIA), reaction(TdApi.ReactionTypeCustomEmoji(5), 2, false, SAM)))
        message(CLUB, MIA, TdApi.MessageVoiceNote(TdApi.VoiceNote().apply { duration = 14; voice = file("voice.oga") }, words(""), false), 60 * 10)
        message(CLUB, MIA, photo("", secret = true), 60 * 9)
        message(CLUB, MIA, photo("Broken"), 60 * 9)
        message(CLUB, SAM, text("Good choice. I read it twice and I still don't understand the last chapter."), 60 * 8).replyTo =
            TdApi.MessageReplyToMessage().apply { chatId = CLUB; messageId = blue.id }
        message(CLUB, SAM, TdApi.MessageUnsupported(), 60 * 7)
        message(CLUB, MIA, text("Встреча в пятницу 🙂 https://example.org/a/very/long/address/that/does/not/fit/on/one/line"), 40)
        message(CLUB, SAM, text("Friday at seven?"), 39)
        tell(TdApi.UpdateBasicGroup(TdApi.BasicGroup().apply { id = 1; memberCount = 3 }))
        chat(CLUB, "Book club", TdApi.ChatTypeBasicGroup(1), unread = 4)
        message(LONG, MIA, text("This message is much higher than the screen. " + (1..60).joinToString(" ") { "Line $it of it." } + " This is the end."), 60 * 30)
        message(LONG, ME, text("ok"), 60 * 29).sendingState = TdApi.MessageSendingStateFailed().apply { error = TdApi.Error(400, "Demo") }
        chat(LONG, "Mia Chen", TdApi.ChatTypePrivate(MIA))
        for (i in 1..400) message(GARDEN, if (i % 5 == 0) SAM else ROSA, text("Message $i of 400" + if (i % 7 == 0) ", a bit longer, so that it needs a second line" else ""), 900 - i)
        tell(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 1; memberCount = 214 }))
        chat(GARDEN, "Garden group with quite a long name", TdApi.ChatTypeSupergroup(1, false), unread = 120)
        chat(NEWS, "News channel", TdApi.ChatTypeSupergroup(2, true), unread = 55)
        chat(BOT, "Weather bot", TdApi.ChatTypePrivate(BOT))
        chat(EMPTY, "Empty chat", TdApi.ChatTypePrivate(SAM))
        chat(ME, "Me", TdApi.ChatTypePrivate(ME))
        message(QUIET, SAM, text("Only the owners write here."), 60 * 24 * 4)
        tell(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 4; memberCount = 9; status = TdApi.ChatMemberStatusMember() }))
        chat(QUIET, "Quiet group", TdApi.ChatTypeSupergroup(4, false))
        tell(TdApi.UpdateChatPermissions(QUIET, TdApi.ChatPermissions()))
        for (i in 1..40) {
            message(100L + i, SAM, text("Old message $i"), 60 * 24 * i)
            chat(100L + i, "Person $i", TdApi.ChatTypePrivate(SAM))
        }
        tell(TdApi.UpdateUnreadChatCount(TdApi.ChatListArchive(), 3, 0, 0, 0, 0))
    }

    private companion object {
        const val ME = 1L
        const val ROSA = 2L
        const val SAM = 3L
        const val MIA = 4L
        const val BOT = 5L
        const val CLUB = -1L
        const val GARDEN = -2L
        const val NEWS = -3L
        const val LONG = 6L
        const val EMPTY = 7L
        const val QUIET = -4L
    }
}
