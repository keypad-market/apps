package io.github.djmcc34.unofficialtelegram

import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentTest {
    private val chats = Chats().apply {
        apply(Fake.user(10, "Rosa", "Diaz"))
        apply(Fake.user(11, "Sam"))
        apply(Fake.user(12, "", type = TdApi.UserTypeDeleted()))
    }
    private fun line(content: TdApi.MessageContent, timer: Boolean = false) = shown(Fake.message(1, content).apply {
        if (timer) selfDestructType = TdApi.MessageSelfDestructTypeTimer(10)
    }, chats).line

    private fun photo(vararg sizes: Triple<Int, Int, Long>) = TdApi.Photo().apply {
        this.sizes = Array(sizes.size) { i ->
            val (w, h, bytes) = sizes[i]
            TdApi.PhotoSize("x", TdApi.File().apply { size = bytes }, w, h, IntArray(0))
        }
    }

    @Test fun textStaysAsItIs() {
        assertEquals("Two  spaces\nand a line", shown(Fake.message(1, Fake.text("Two  spaces\nand a line")), chats).text)
        assertEquals("in the list it is one line", "Two spaces and a line", line(Fake.text("Two  spaces\nand a line")))
    }

    @Test fun photosSayTheSizeThatWillBeDownloaded() {
        val shelf = photo(Triple(90, 67, 2_000), Triple(320, 240, 21_000), Triple(1280, 960, 180_000))
        assertEquals("Photo, 21 KB: My shelf", line(TdApi.MessagePhoto(shelf, null, Fake.words("My shelf"), false, false, false)))
        assertEquals(90, best(photo(Triple(40, 30, 1), Triple(90, 67, 2)))?.width)
        assertNull(best(photo()))
    }

    @Test fun selfDestructingPhotosAreNamedButNeverOpened() {
        val m = Fake.message(1, TdApi.MessagePhoto(photo(Triple(320, 240, 5)), null, Fake.words(""), false, false, true))
        assertEquals(Kind.UNSHOWN, shown(m, chats).kind)
        assertEquals("Self-destructing voice message: can't be shown here",
            line(TdApi.MessageVoiceNote(TdApi.VoiceNote().apply { duration = 3 }, Fake.words(""), false), timer = true))
    }

    @Test fun whatCantBeShownIsNamed() {
        assertEquals("Sticker 🙂: can't be shown here", line(TdApi.MessageSticker(TdApi.Sticker().apply { emoji = "🙂" }, false)))
        assertEquals("This kind of message: can't be shown here", line(TdApi.MessageUnsupported()))
        assertEquals("This kind of message: can't be shown here", line(TdApi.MessageGiveawayCreated()))
    }

    @Test fun groupEventsNameThePeople() {
        assertEquals("Rosa Diaz added Sam, Deleted account", line(TdApi.MessageChatAddMembers(longArrayOf(11, 12))))
        assertEquals("Rosa Diaz joined", line(TdApi.MessageChatAddMembers(longArrayOf(10))))
        assertEquals("Rosa Diaz left", line(TdApi.MessageChatDeleteMember(10)))
        assertEquals("Rosa Diaz removed Someone", line(TdApi.MessageChatDeleteMember(99)))
    }

    @Test fun datesAreShort() {
        val now = ZonedDateTime.of(2026, 12, 25, 18, 0, 0, 0, ZoneOffset.UTC)
        fun date(at: ZonedDateTime, time: Boolean = false) = shortDate(at.toInstant().toEpochMilli(), now.toInstant().toEpochMilli(), true, time, ZoneOffset.UTC)
        assertEquals("9:05", date(now.withHour(9).withMinute(5), time = true))
        assertEquals("Thu", date(now.minusDays(1)))
        assertEquals("Thu 18:00", date(now.minusDays(1), time = true))
        assertEquals("Dec 18", date(now.minusDays(7)))
        assertEquals("12/25/25", date(now.minusYears(1)))
    }

    @Test fun errorsAreInPlainWords() {
        assertEquals("Too many tries. Telegram says: wait 2 minutes.", problem(TdApi.Error(429, "Too Many Requests: retry after 61")))
        assertEquals("Too many tries. Telegram says: wait 24 hours.", problem(TdApi.Error(420, "FLOOD_WAIT_86000")))
        assertEquals("That password isn't right.", problem(TdApi.Error(400, "PASSWORD_HASH_INVALID")))
        assertTrue(problem(TdApi.Error(500, "Odd")).endsWith("Odd"))
    }

    @Test fun phoneNumbers() {
        assertEquals("+15550100123", phoneNumber("+1 (555) 010-0123"))
        assertNull(phoneNumber("+1"))
    }

    @Test fun lengths() {
        assertEquals("0:14", clock(14))
        assertEquals("1:02:03", clock(3723))
        assertEquals("1 day", span(86400))
        assertEquals("30 seconds", span(30))
    }

    @Test fun reactionsNameOnePersonAndCountMore() {
        val chats = Chats().apply { apply(Fake.user(10, "Rosa", "Diaz")) }
        fun one(type: TdApi.ReactionType, count: Int, mine: Boolean) = TdApi.MessageReaction(type, count, mine, null, arrayOf(TdApi.MessageSenderUser(10)))
        val m = Fake.message(1)
        assertEquals("", reactions(m, chats))
        val list = arrayOf(one(TdApi.ReactionTypeEmoji("\u2764"), 1, false), one(TdApi.ReactionTypeEmoji("👍"), 3, true), one(TdApi.ReactionTypeCustomEmoji(7), 2, false))
        m.interactionInfo = TdApi.MessageInteractionInfo(0, 0, null, TdApi.MessageReactions(list, false, null, false))
        assertEquals("\u2764\uFE0F Rosa  👍 3 with you  special emoji 2", reactions(m, chats))
        assertEquals(setOf("👍"), myReactions(m))
    }

    @Test fun offersOnlyFreeReactionsOnce() {
        fun some(vararg emojis: String) = emojis.map { TdApi.AvailableReaction(TdApi.ReactionTypeEmoji(it), it == "💎") }.toTypedArray()
        assertEquals(listOf("👍", "🔥", "🎉"), freeReactions(TdApi.AvailableReactions(some("👍", "💎"), some("🔥"), some("🎉", "👍"), true, false, null)))
    }

    @Test fun aFoundWordCanBeSeen() {
        assertEquals("The blue one!", snippet("The blue one!", "BLUE"))
        assertEquals("nothing here", snippet("nothing here", "blue"))
        val found = snippet("Good choice. I read it twice and I still don't understand the last chapter.", "understand")
        assertEquals("…still don't understand the last chapter.", found)
    }

    @Test fun picksAPhotoForTheScreenAndOneForLookingClosely() {
        fun photo(vararg sizes: Pair<Int, Int>) = TdApi.Photo().apply { this.sizes = sizes.map { TdApi.PhotoSize("", null, it.first, it.second, null) }.toTypedArray() }
        val usual = photo(90 to 67, 320 to 240, 800 to 600, 1280 to 960, 2560 to 1920)
        assertEquals(320, best(usual)!!.width)
        assertEquals(1280, largest(usual)!!.width)
        assertEquals("nothing better there", 90, largest(photo(90 to 67))!!.width)
    }

    @Test fun sizesInWords() = assertEquals(listOf("0 KB", "1 KB", "84 KB", "1.2 MB"), listOf(0L, 5L, 84_100L, 1_230_000L).map(::bytesText))
}
