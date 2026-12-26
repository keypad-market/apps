package io.github.djmcc34.unofficialtelegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsTest {
    private val chats = Chats().apply {
        apply(Fake.user(10, "Rosa", "Diaz"))
        apply(Fake.chat(1, "Rosa Diaz", TdApi.ChatTypePrivate(10), 50))
        apply(Fake.chat(3, "Book club", TdApi.ChatTypeBasicGroup(3), 60))
    }
    private val news = News()

    private fun notice(id: Int, chat: Long, words: String, preview: Boolean = true) =
        TdApi.Notification(id, 100 + id, false, TdApi.NotificationTypeNewMessage(Fake.message(id.toLong(), Fake.text(words), chat), preview))

    private fun tell(chat: Long, total: Int, added: List<TdApi.Notification> = emptyList(), removed: IntArray = IntArray(0)) =
        news.apply(TdApi.UpdateNotificationGroup(7, TdApi.NotificationGroupTypeMessages(), chat, chat, -1, total, added.toTypedArray(), removed))

    @Test fun addsAndTakesBack() {
        tell(1, 1, listOf(notice(1, 1, "Hello")))
        tell(1, 2, listOf(notice(2, 1, "Are you there?")))
        assertEquals(listOf("Hello", "Are you there?"), news[7]!!.lines(chats))
        assertEquals(2, news[7]!!.total)
        assertEquals("of the newest", 102, news[7]!!.date)
        tell(1, 1, removed = intArrayOf(2)) // deleted by its sender
        assertEquals(listOf("Hello"), news[7]!!.lines(chats))
        tell(1, 0, removed = intArrayOf(1)) // read on another phone
        assertNull(news[7])
    }

    @Test fun groupsNameTheSenderAndHiddenTextStaysHidden() {
        tell(3, 2, listOf(notice(1, 3, "Friday?"), notice(2, 3, "secret plan", preview = false)))
        assertEquals(listOf("Rosa: Friday?", "Rosa: New message"), news[7]!!.lines(chats))
    }

    @Test fun editsWhatWasTold() {
        news.start(TdApi.UpdateActiveNotifications(arrayOf(TdApi.NotificationGroup(7, TdApi.NotificationGroupTypeMessages(), 1, 1, arrayOf(notice(1, 1, "Helo"))))))
        assertTrue(news.change(TdApi.UpdateNotification(7, notice(1, 1, "Hello"))))
        assertEquals(listOf("Hello"), news[7]!!.lines(chats))
        assertFalse(news.change(TdApi.UpdateNotification(8, notice(1, 1, "Hello"))))
    }

    @Test fun aReusedNumberForgetsTheOldChat() {
        tell(1, 1, listOf(notice(1, 1, "Hello")))
        tell(3, 1, listOf(notice(2, 3, "Friday?")))
        assertEquals(listOf("Rosa: Friday?"), news[7]!!.lines(chats))
    }
}
