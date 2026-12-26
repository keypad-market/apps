package io.github.djmcc34.unofficialtelegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up people and chats. */
internal object Fake {
    fun user(id: Long, first: String, last: String = "", type: TdApi.UserType = TdApi.UserTypeRegular()) = TdApi.UpdateUser(TdApi.User().apply {
        this.id = id
        firstName = first
        lastName = last
        this.type = type
        status = TdApi.UserStatusEmpty()
    })

    fun position(order: Long, list: TdApi.ChatList = TdApi.ChatListMain()) = TdApi.ChatPosition(list, order, false, null)

    fun chat(id: Long, title: String, type: TdApi.ChatType, order: Long, unread: Int = 0) = TdApi.UpdateNewChat(TdApi.Chat().apply {
        this.id = id
        this.title = title
        this.type = type
        positions = if (order == 0L) emptyArray() else arrayOf(position(order))
        unreadCount = unread
    })

    fun message(id: Long, content: TdApi.MessageContent = text("m$id"), chat: Long = 1, sender: Long = 10) = TdApi.Message().apply {
        this.id = id
        chatId = chat
        senderId = TdApi.MessageSenderUser(sender)
        this.content = content
    }

    fun words(s: String) = TdApi.FormattedText(s, emptyArray())
    fun text(s: String) = TdApi.MessageText(words(s), null, null)
}

class ChatsTest {
    private val chats = Chats().apply {
        apply(Fake.user(10, "Rosa", "Diaz"))
        apply(Fake.user(11, "Helper", type = TdApi.UserTypeBot()))
        apply(Fake.chat(1, "Rosa Diaz", TdApi.ChatTypePrivate(10), 50, unread = 2))
        apply(Fake.chat(2, "Helper", TdApi.ChatTypePrivate(11), 90, unread = 7))
        apply(Fake.chat(3, "Book club", TdApi.ChatTypeBasicGroup(3), 60, unread = 1))
        apply(Fake.chat(4, "Garden", TdApi.ChatTypeSupergroup(3, false), 40))
        apply(Fake.chat(5, "News", TdApi.ChatTypeSupergroup(5, true), 80, unread = 100))
        apply(Fake.chat(6, "Hidden", TdApi.ChatTypeSecret(6, 10), 70))
        apply(Fake.chat(7, "Not in the list", TdApi.ChatTypePrivate(12), 0))
    }

    private fun names() = chats.shown().map { it.title }

    @Test fun showsPeopleAndGroupsNewestFirst() {
        assertEquals(listOf("Book club", "Rosa Diaz", "Garden"), names())
        assertEquals("channel, bot and secret chat are counted", 3, chats.left())
        assertEquals("only what is shown counts as unread", 3, chats.unread())
    }

    @Test fun followsNewMessagesAndReading() {
        chats.apply(TdApi.UpdateChatLastMessage(1, Fake.message(9), arrayOf(Fake.position(99))))
        assertEquals("Rosa Diaz", names().first())
        chats.apply(TdApi.UpdateChatReadInbox(1, 9, 0))
        assertEquals(1, chats.unread())
        chats.apply(TdApi.UpdateMessageContent(1, 9, Fake.text("changed")))
        assertEquals("changed", shown(chats[1]!!.lastMessage!!, chats).text)
    }

    @Test fun archivedOrLeftChatsDisappear() {
        chats.apply(TdApi.UpdateChatPosition(3, Fake.position(5, TdApi.ChatListArchive())))
        assertEquals("the place in the archive changes nothing in the main list", 3, names().size)
        chats.apply(TdApi.UpdateChatPosition(3, Fake.position(0)))
        assertEquals(listOf("Rosa Diaz", "Garden"), names())
    }

    @Test fun groupsWithTheSameNumberKeepTheirOwnCount() {
        chats.apply(TdApi.UpdateBasicGroup(TdApi.BasicGroup().apply { id = 3; memberCount = 6 }))
        chats.apply(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 3; memberCount = 200 }))
        assertEquals(6, chats.memberCount(chats[3]!!))
        assertEquals(200, chats.memberCount(chats[4]!!))
    }

    @Test fun knowsWhereYouMayWrite() {
        val garden = chats[4]!!
        fun iAm(status: TdApi.ChatMemberStatus) = chats.apply(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 3; this.status = status }))
        fun rights(write: Boolean) = TdApi.ChatPermissions().apply { canSendBasicMessages = write }
        assertTrue("a person", chats.canWrite(chats[1]!!))
        iAm(TdApi.ChatMemberStatusMember())
        assertTrue(chats.canWrite(garden))
        chats.apply(TdApi.UpdateChatPermissions(4, rights(false)))
        assertFalse("nobody may write", chats.canWrite(garden))
        iAm(TdApi.ChatMemberStatusAdministrator())
        assertTrue("but admins may", chats.canWrite(garden))
        chats.apply(TdApi.UpdateChatPermissions(4, rights(true)))
        iAm(TdApi.ChatMemberStatusRestricted(true, 0, rights(false)))
        assertFalse(chats.canWrite(garden))
        iAm(TdApi.ChatMemberStatusLeft())
        assertFalse(chats.canWrite(garden))
        assertTrue("the small group with the same number", chats.canWrite(chats[3]!!))
    }

    @Test fun theChatWithYourselfHasItsOwnName() {
        chats.apply(TdApi.UpdateOption("my_id", TdApi.OptionValueInteger(10)))
        assertEquals("Saved Messages", chats.name(chats[1]!!))
        assertEquals("Book club", chats.name(chats[3]!!))
    }

    @Test fun someoneIsOnlineOnlyUntilItExpires() {
        chats.apply(TdApi.UpdateUserStatus(10, TdApi.UserStatusOnline(100)))
        assertTrue(chats.isOnline(chats[1]!!, 99_000))
        assertFalse(chats.isOnline(chats[1]!!, 101_000))
    }
}

class HistoryTest {
    private val history = History(1).apply { add(listOf(5L, 3L, 4L).map { Fake.message(it) }) }
    private fun ids() = history.messages.map { it.id }

    @Test fun staysInOrderWithoutDoubles() {
        assertEquals(1, history.add(listOf(Fake.message(4), Fake.message(1))))
        assertEquals(listOf(1L, 3L, 4L, 5L), ids())
    }

    @Test fun newMessagesOnlyJoinAtTheEnd() {
        assertFalse(history.apply(TdApi.UpdateNewMessage(Fake.message(9))))
        history.atEnd = true
        assertTrue(history.apply(TdApi.UpdateNewMessage(Fake.message(9))))
        assertFalse("another chat", history.apply(TdApi.UpdateNewMessage(Fake.message(10, chat = 2))))
        assertEquals(listOf(3L, 4L, 5L, 9L), ids())
    }

    @Test fun deletedMessagesGoButForgottenOnesStay() {
        history.apply(TdApi.UpdateDeleteMessages(1, longArrayOf(3), false, true))
        assertEquals(3, ids().size)
        history.apply(TdApi.UpdateDeleteMessages(1, longArrayOf(3, 5), true, false))
        assertEquals(listOf(4L), ids())
    }

    @Test fun aSentMessageGetsItsFinalNumber() {
        history.apply(TdApi.UpdateMessageSendSucceeded(Fake.message(8), 5))
        assertEquals(listOf(3L, 4L, 8L), ids())
    }

    @Test fun aSelfDestructedPhotoIsReplaced() {
        history.apply(TdApi.UpdateMessageContent(1, 4, TdApi.MessageExpiredPhoto()))
        assertEquals("Self-destructed photo", shown(history.messages[1], Chats()).text)
    }

    @Test fun aLongHistoryLosesTheFarEnd() {
        history.add((10L..400L).map { Fake.message(it) })
        history.atEnd = true
        history.atStart = true
        history.trim(5)
        assertEquals(300, ids().size)
        assertEquals(3L, ids().first())
        assertFalse(history.atEnd)
        history.add((10L..400L).map { Fake.message(it) })
        history.trim(390)
        assertEquals(400L, ids().last())
        assertFalse(history.atStart)
    }
}
