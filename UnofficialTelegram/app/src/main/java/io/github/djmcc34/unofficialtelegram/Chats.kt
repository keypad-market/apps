package io.github.djmcc34.unofficialtelegram

import org.drinkless.tdlib.TdApi

/** What TDLib has told about chats and people. Knows which chats are shown, and in which order. */
class Chats {
    private val all = HashMap<Long, TdApi.Chat>()
    private val users = HashMap<Long, TdApi.User>()
    private val members = HashMap<Long, Int>() // by group id, negative for supergroups
    private val statuses = HashMap<Long, TdApi.ChatMemberStatus>() // the owner's own place in a group, by the same numbers
    private var me = 0L
    private val inboxes = HashSet<Long>() // supergroups that are really a channel's inbox
    private var sorted: List<TdApi.Chat>? = null

    /** Archived chats aren't loaded, only counted. */
    var archived = 0
        private set

    operator fun get(id: Long): TdApi.Chat? = all[id]
    fun user(id: Long): TdApi.User? = users[id]

    /** The chats this app shows, newest first. */
    fun shown(): List<TdApi.Chat> = sorted ?: all.values.filter { order(it) != 0L && canShow(it) }
        .sortedWith(compareByDescending<TdApi.Chat> { order(it) }.thenByDescending { it.id }).also { sorted = it }

    /** Channels, bots and secret chats in the list. */
    fun left(): Int = all.values.count { order(it) != 0L && !canShow(it) }

    fun unread(): Int = shown().sumOf { it.unreadCount }

    private fun order(chat: TdApi.Chat) = chat.positions.firstOrNull { it.list is TdApi.ChatListMain }?.order ?: 0L

    fun canShow(chat: TdApi.Chat): Boolean = when (val type = chat.type) {
        is TdApi.ChatTypePrivate -> users[type.userId]?.type !is TdApi.UserTypeBot
        is TdApi.ChatTypeBasicGroup -> true
        is TdApi.ChatTypeSupergroup -> !type.isChannel && type.supergroupId !in inboxes
        else -> false
    }

    fun isGroup(chat: TdApi.Chat) = chat.type !is TdApi.ChatTypePrivate

    private fun group(chat: TdApi.Chat): Long = when (val type = chat.type) {
        is TdApi.ChatTypeBasicGroup -> type.basicGroupId
        is TdApi.ChatTypeSupergroup -> -type.supergroupId
        else -> 0
    }

    fun memberCount(chat: TdApi.Chat): Int = members[group(chat)] ?: 0

    /** The chat with yourself. */
    fun isSaved(chat: TdApi.Chat) = me != 0L && (chat.type as? TdApi.ChatTypePrivate)?.userId == me

    /** Whether you may write here, as far as is known. Telegram has the last word. */
    fun canWrite(chat: TdApi.Chat): Boolean {
        (chat.type as? TdApi.ChatTypePrivate)?.let { return users[it.userId]?.type !is TdApi.UserTypeDeleted }
        val everyone = chat.permissions?.canSendBasicMessages != false
        return when (val status = statuses[group(chat)]) {
            null, is TdApi.ChatMemberStatusCreator, is TdApi.ChatMemberStatusAdministrator -> true
            is TdApi.ChatMemberStatusMember -> everyone
            is TdApi.ChatMemberStatusRestricted -> everyone && status.isMember && status.permissions.canSendBasicMessages
            else -> false // left or thrown out
        }
    }

    fun isOnline(chat: TdApi.Chat, now: Long): Boolean {
        val status = (chat.type as? TdApi.ChatTypePrivate)?.let { users[it.userId]?.status } as? TdApi.UserStatusOnline
        return status != null && status.expires * 1000L > now
    }

    fun name(chat: TdApi.Chat): String = if (isSaved(chat)) "Saved Messages" else chat.title.ifEmpty { DELETED }

    fun name(userId: Long): String {
        val user = users[userId] ?: return UNKNOWN
        return "${user.firstName} ${user.lastName}".trim().ifEmpty { DELETED }
    }

    fun name(sender: TdApi.MessageSender): String = when (sender) {
        is TdApi.MessageSenderUser -> name(sender.userId)
        is TdApi.MessageSenderChat -> all[sender.chatId]?.let(::name) ?: UNKNOWN
        else -> UNKNOWN
    }

    fun apply(update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateNewChat -> all[update.chat.id] = update.chat
            is TdApi.UpdateUser -> users[update.user.id] = update.user
            is TdApi.UpdateUserStatus -> users[update.userId]?.status = update.status
            is TdApi.UpdateOption -> if (update.name == "my_id") me = (update.value as? TdApi.OptionValueInteger)?.value ?: 0
            is TdApi.UpdateBasicGroup -> {
                members[update.basicGroup.id] = update.basicGroup.memberCount
                update.basicGroup.status?.let { statuses[update.basicGroup.id] = it }
            }
            is TdApi.UpdateSupergroup -> {
                members[-update.supergroup.id] = update.supergroup.memberCount
                update.supergroup.status?.let { statuses[-update.supergroup.id] = it }
                if (update.supergroup.isDirectMessagesGroup) inboxes += update.supergroup.id
            }
            is TdApi.UpdateChatTitle -> all[update.chatId]?.title = update.title
            is TdApi.UpdateChatLastMessage -> all[update.chatId]?.let {
                it.lastMessage = update.lastMessage
                it.positions = update.positions
            }
            is TdApi.UpdateChatPermissions -> all[update.chatId]?.permissions = update.permissions
            is TdApi.UpdateChatDraftMessage -> all[update.chatId]?.let {
                it.draftMessage = update.draftMessage
                it.positions = update.positions
            }
            is TdApi.UpdateChatPosition -> all[update.chatId]?.let { chat ->
                val others = chat.positions.filter { it.list.javaClass != update.position.list.javaClass }
                chat.positions = (others + update.position).toTypedArray()
            }
            is TdApi.UpdateChatReadInbox -> all[update.chatId]?.let {
                it.lastReadInboxMessageId = update.lastReadInboxMessageId
                it.unreadCount = update.unreadCount
            }
            is TdApi.UpdateChatReadOutbox -> all[update.chatId]?.lastReadOutboxMessageId = update.lastReadOutboxMessageId
            is TdApi.UpdateMessageContent -> all[update.chatId]?.lastMessage?.let { if (it.id == update.messageId) it.content = update.newContent }
            is TdApi.UpdateUnreadChatCount -> if (update.chatList is TdApi.ChatListArchive) archived = update.totalCount
            else -> return
        }
        sorted = null
    }

    private companion object {
        const val DELETED = "Deleted account"
        const val UNKNOWN = "Someone"
    }
}

/** The loaded part of the open chat, oldest message first. It can grow at both ends. */
class History(val chatId: Long) {
    val messages = ArrayList<TdApi.Message>()
    var atStart = false
    var atEnd = false

    fun indexOf(id: Long) = messages.binarySearchBy(id) { it.id }

    /** Returns how many of [more] are new. */
    fun add(more: List<TdApi.Message>): Int {
        var added = 0
        for (m in more) {
            val at = indexOf(m.id)
            if (at >= 0) messages[at] = m else {
                messages.add(-at - 1, m)
                added++
            }
        }
        return added
    }

    /** Keeps memory small after a long way back or forward: drops messages at the far end from [index]. */
    fun trim(index: Int) {
        val extra = messages.size - MOST
        if (extra <= 0) return
        if (index < messages.size / 2) {
            messages.subList(messages.size - extra, messages.size).clear()
            atEnd = false
        } else {
            messages.subList(0, extra).clear()
            atStart = false
        }
    }

    /** True if something in this chat changed. */
    fun apply(update: TdApi.Object): Boolean {
        when (update) {
            is TdApi.UpdateNewMessage -> if (update.message.chatId == chatId && atEnd) add(listOf(update.message)) else return false
            is TdApi.UpdateMessageSendSucceeded -> if (update.message.chatId == chatId) replace(update.oldMessageId, update.message) else return false
            is TdApi.UpdateMessageSendFailed -> if (update.message.chatId == chatId) replace(update.oldMessageId, update.message) else return false
            is TdApi.UpdateMessageContent -> find(update.chatId, update.messageId)?.content = update.newContent
            is TdApi.UpdateMessageInteractionInfo -> find(update.chatId, update.messageId)?.interactionInfo = update.interactionInfo
            is TdApi.UpdateMessageEdited -> find(update.chatId, update.messageId)?.editDate = update.editDate
            // "From cache" only means that TDLib forgot them to save memory.
            is TdApi.UpdateDeleteMessages -> if (update.chatId == chatId && update.isPermanent && !update.fromCache) {
                val gone = update.messageIds.toHashSet()
                messages.removeAll { it.id in gone }
            } else return false
            else -> return false
        }
        return true
    }

    private fun find(chat: Long, id: Long) = if (chat == chatId) messages.getOrNull(indexOf(id)) else null

    private fun replace(old: Long, message: TdApi.Message) {
        val at = indexOf(old)
        if (at < 0) return
        messages.removeAt(at)
        add(listOf(message))
    }

    private companion object {
        const val MOST = 300
    }
}
