package io.github.djmcc34.unofficialtelegram

import org.drinkless.tdlib.TdApi

/** The new messages TDLib wants to tell about, by its own groups: one for each chat, and one more for replies to you. */
class News {
    class Group(val chatId: Long, var total: Int) {
        val items = ArrayList<TdApi.Notification>()
        val date get() = items.last().date

        /** One line for each message, the newest last. */
        fun lines(chats: Chats): List<String> = items.mapNotNull {
            val type = it.type as? TdApi.NotificationTypeNewMessage ?: return@mapNotNull null
            val text = if (type.showPreview) shown(type.message, chats).line else "New message"
            val group = chats[chatId]?.let(chats::isGroup) == true
            if (group && !(type.showPreview && shown(type.message, chats).kind == Kind.EVENT)) chats.name(type.message.senderId).substringBefore(' ') + ": " + text else text
        }
    }

    private val groups = HashMap<Int, Group>()

    /** Null when there is nothing left to tell. */
    operator fun get(id: Int): Group? = groups[id]

    /** What was already told before the app was started. */
    fun start(update: TdApi.UpdateActiveNotifications) {
        for (g in update.groups) if (g.notifications.isNotEmpty()) groups[g.id] = Group(g.chatId, g.totalCount).apply { items += g.notifications }
    }

    fun change(update: TdApi.UpdateNotification): Boolean {
        val items = groups[update.notificationGroupId]?.items ?: return false
        val at = items.indexOfFirst { it.id == update.notification.id }
        if (at >= 0) items[at] = update.notification
        return at >= 0
    }

    fun apply(update: TdApi.UpdateNotificationGroup) {
        val group = groups[update.notificationGroupId]?.takeIf { it.chatId == update.chatId } ?: Group(update.chatId, 0)
        group.total = update.totalCount
        group.items.removeAll { it.id in update.removedNotificationIds }
        group.items += update.addedNotifications
        group.items.sortBy { it.id }
        if (group.items.isEmpty()) groups -= update.notificationGroupId else groups[update.notificationGroupId] = group
    }
}
