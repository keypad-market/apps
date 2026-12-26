package io.github.djmcc34.unofficialtelegram

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.drinkless.tdlib.TdApi

enum class Kind { TEXT, PHOTO, VOICE, UNSHOWN, EVENT }

/** How a message is shown. [label] is what it is, unless it is plain text. */
class Shown(val kind: Kind, val label: String, val text: String) {
    /** For the chat list and for quotes. */
    val line get() = listOf(label, text).filter { it.isNotEmpty() }.joinToString(": ").replace(Regex("\\s+"), " ").trim()
}

private const val UNSHOWN = "can't be shown here"

/** Every kind of message gets words: nothing is left out silently. */
fun shown(message: TdApi.Message, chats: Chats): Shown {
    val who = chats.name(message.senderId)
    val timed = message.selfDestructType != null
    fun unshown(what: String, text: TdApi.FormattedText? = null) = Shown(Kind.UNSHOWN, "$what: $UNSHOWN", text?.text.orEmpty())
    fun event(text: String) = Shown(Kind.EVENT, "", text)
    fun people(ids: LongArray) = ids.joinToString(", ") { chats.name(it) }
    return when (val c = message.content) {
        is TdApi.MessageText -> Shown(Kind.TEXT, "", c.text.text)
        is TdApi.MessageAnimatedEmoji -> Shown(Kind.TEXT, "", c.emoji)
        is TdApi.MessagePhoto ->
            if (timed || c.isSecret) unshown("Self-destructing photo", c.caption)
            else Shown(Kind.PHOTO, "Photo" + best(c.photo)?.photo?.let { sizeText(it) }.orEmpty(), c.caption.text)
        is TdApi.MessageVoiceNote ->
            if (timed) unshown("Self-destructing voice message", c.caption)
            else Shown(Kind.VOICE, "Voice message, ${clock(c.voiceNote.duration)}", c.caption.text)
        is TdApi.MessageVideo -> unshown(if (timed || c.isSecret) "Self-destructing video" else "Video, ${clock(c.video.duration)}", c.caption)
        is TdApi.MessageVideoNote -> unshown("Video message, ${clock(c.videoNote.duration)}")
        is TdApi.MessageSticker -> unshown("Sticker ${c.sticker.emoji}".trim())
        is TdApi.MessageAnimation -> unshown("GIF", c.caption)
        is TdApi.MessageAudio -> unshown("Music" + c.audio.title.let { if (it.isEmpty()) "" else " \"$it\"" }, c.caption)
        is TdApi.MessageDocument -> unshown("File \"${c.document.fileName}\"", c.caption)
        is TdApi.MessageRichMessage -> unshown("Message with a page layout")
        is TdApi.MessagePaidMedia -> unshown("Paid photo or video", c.caption)
        is TdApi.MessageLocation, is TdApi.MessageLiveLocation, is TdApi.MessageVenue -> unshown("Location")
        is TdApi.MessageContact -> unshown("Contact ${c.contact.firstName} ${c.contact.lastName}".trim())
        is TdApi.MessagePoll -> unshown("Poll", c.poll.question)
        is TdApi.MessageDice -> unshown("Dice ${c.emoji}")
        is TdApi.MessageGame -> unshown("Game")
        is TdApi.MessageStory -> unshown("Story")
        is TdApi.MessageChecklist -> unshown("Checklist")
        is TdApi.MessageInvoice -> unshown("Invoice")
        is TdApi.MessageExpiredPhoto -> event("Self-destructed photo")
        is TdApi.MessageExpiredVideo, is TdApi.MessageExpiredVideoNote -> event("Self-destructed video")
        is TdApi.MessageExpiredVoiceNote -> event("Self-destructed voice message")
        is TdApi.MessageCall -> event((if (c.isVideo) "Video call" else "Call") + if (c.duration > 0) ", ${clock(c.duration)}" else ", not answered")
        is TdApi.MessageGroupCall -> event("Group call")
        is TdApi.MessageVideoChatScheduled, is TdApi.MessageVideoChatStarted, is TdApi.MessageInviteVideoChatParticipants -> event("Voice chat started")
        is TdApi.MessageVideoChatEnded -> event("Voice chat ended")
        is TdApi.MessageBasicGroupChatCreate -> event("$who made the group \"${c.title}\"")
        is TdApi.MessageSupergroupChatCreate -> event("The group \"${c.title}\" was made")
        is TdApi.MessageChatUpgradeTo, is TdApi.MessageChatUpgradeFrom -> event("The group became a large group")
        is TdApi.MessageChatChangeTitle -> event("$who named the group \"${c.title}\"")
        is TdApi.MessageChatChangePhoto -> event("$who changed the picture")
        is TdApi.MessageChatDeletePhoto -> event("$who removed the picture")
        is TdApi.MessageChatAddMembers -> {
            val self = (message.senderId as? TdApi.MessageSenderUser)?.userId
            event(if (c.memberUserIds.singleOrNull() == self) "$who joined" else "$who added ${people(c.memberUserIds)}")
        }
        is TdApi.MessageChatJoinByLink, is TdApi.MessageChatJoinByRequest -> event("$who joined")
        is TdApi.MessageChatDeleteMember -> {
            val self = (message.senderId as? TdApi.MessageSenderUser)?.userId
            event(if (c.userId == self) "$who left" else "$who removed ${chats.name(c.userId)}")
        }
        is TdApi.MessagePinMessage -> event("$who pinned a message")
        is TdApi.MessageScreenshotTaken -> event("$who took a screenshot")
        is TdApi.MessageChatSetMessageAutoDeleteTime ->
            event(if (c.messageAutoDeleteTime == 0) "$who turned auto-delete off" else "$who set auto-delete to ${span(c.messageAutoDeleteTime)}")
        is TdApi.MessageContactRegistered -> event("$who joined Telegram")
        is TdApi.MessageCustomServiceAction -> event(c.text)
        else -> unshown("This kind of message")
    }
}

/** TDLib leaves out the sign that makes a heart red instead of a plain letter. */
fun coloured(emoji: String) = if (emoji.length == 1) emoji + "\uFE0F" else emoji

/** Your own reactions to a message. */
fun myReactions(message: TdApi.Message): Set<String> =
    message.interactionInfo?.reactions?.reactions.orEmpty().filter { it.isChosen }.mapNotNull { (it.type as? TdApi.ReactionTypeEmoji)?.emoji }.toSet()

/** The emojis that can be used without paying, the likeliest first. */
fun freeReactions(found: TdApi.AvailableReactions): List<String> =
    (found.topReactions + found.recentReactions + found.popularReactions).filter { !it.needsPremium }.mapNotNull { (it.type as? TdApi.ReactionTypeEmoji)?.emoji }.distinct()

/** The reactions below a message: a lone one with a name, more with their number. */
fun reactions(message: TdApi.Message, chats: Chats): String = message.interactionInfo?.reactions?.reactions.orEmpty().joinToString("  ") {
    val sign = when (val type = it.type) {
        is TdApi.ReactionTypeEmoji -> coloured(type.emoji)
        is TdApi.ReactionTypePaid -> "paid star"
        else -> "special emoji"
    }
    val sender = it.recentSenderIds?.firstOrNull()
    val who = when {
        it.totalCount > 1 -> if (it.isChosen) "${it.totalCount} with you" else "${it.totalCount}"
        it.isChosen -> "you"
        sender != null -> chats.name(sender).substringBefore(' ')
        else -> "1"
    }
    "$sign $who"
}

/** Where a forwarded message came from, or null. */
fun forwardedFrom(message: TdApi.Message, chats: Chats): String? = when (val origin = message.forwardInfo?.origin) {
    null -> null
    is TdApi.MessageOriginUser -> chats.name(origin.senderUserId)
    is TdApi.MessageOriginHiddenUser -> origin.senderName
    is TdApi.MessageOriginChat -> chats[origin.senderChatId]?.title ?: "a group"
    is TdApi.MessageOriginChannel -> chats[origin.chatId]?.title ?: "a channel"
    else -> "someone"
}

/** The one for looking closely, but nothing huge. */
fun largest(photo: TdApi.Photo): TdApi.PhotoSize? = photo.sizes.filter { it.width <= 1280 && it.height <= 1280 }.maxByOrNull { it.width * it.height } ?: best(photo)

/** [line] from a little before [query], so that it can be seen in one short line. */
fun snippet(line: String, query: String): String {
    val at = line.indexOf(query, ignoreCase = true)
    if (at < 20) return line
    val from = line.lastIndexOf(' ', at - 8)
    return if (from < 0) line else "…" + line.substring(from + 1)
}

/** The smallest version that fills the 240x320 screen, else the largest there is. */
fun best(photo: TdApi.Photo): TdApi.PhotoSize? =
    photo.sizes.filter { it.width >= 240 && it.height >= 240 }.minByOrNull { it.width * it.height } ?: photo.sizes.maxByOrNull { it.width * it.height }

private fun sizeText(file: TdApi.File): String = maxOf(file.size, file.expectedSize).let { if (it <= 0) "" else ", ${bytesText(it)}" }

/** "84 KB" or "1.2 MB". */
fun bytesText(bytes: Long): String = when {
    bytes <= 0 -> "0 KB"
    bytes < 1_000_000 -> "${maxOf(1, bytes / 1000)} KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
}

/** 0:14, 12:05 or 1:02:03. */
fun clock(seconds: Int): String {
    val rest = String.format(Locale.US, "%02d", seconds % 60)
    return if (seconds < 3600) "${seconds / 60}:$rest" else String.format(Locale.US, "%d:%02d:%s", seconds / 3600, seconds / 60 % 60, rest)
}

/** "1 minute", "3 hours", "7 days". */
fun span(seconds: Int): String {
    val (count, unit) = when {
        seconds < 60 -> seconds to "second"
        seconds < 3600 -> (seconds + 59) / 60 to "minute"
        seconds < 86400 -> (seconds + 3599) / 3600 to "hour"
        else -> (seconds + 86399) / 86400 to "day"
    }
    return if (count == 1) "1 $unit" else "$count ${unit}s"
}

/** "9:41" today, "Thu" this week, "Dec 3" this year, else "12/3/25". [withTime] adds the time to the older ones. */
fun shortDate(time: Long, now: Long, clock24: Boolean, withTime: Boolean = false, zone: ZoneId = ZoneId.systemDefault()): String {
    if (time <= 0) return ""
    val at = Instant.ofEpochMilli(time).atZone(zone)
    val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = at.toLocalDate()
    val hour = if (clock24) "H:mm" else "h:mm a"
    val date = when {
        day == today -> return at.format(DateTimeFormatter.ofPattern(hour, Locale.US))
        day < today && day > today.minusDays(7) -> "EEE"
        day.year == today.year -> "MMM d"
        else -> "M/d/yy"
    }
    return at.format(DateTimeFormatter.ofPattern(if (withTime) "$date $hour" else date, Locale.US))
}

/** What went wrong, in plain words. */
fun problem(error: TdApi.Error): String {
    val said = error.message
    val wait = Regex("(?:retry after |FLOOD_WAIT_|FLOOD_PREMIUM_WAIT_)(\\d+)").find(said)?.groupValues?.get(1)?.toIntOrNull()
    return when {
        said == "PEER_FLOOD" -> "Telegram has limited your account for now. Ask @SpamBot why, in the official app."
        said == "USER_IS_BLOCKED" -> "This person has blocked you."
        said == "YOU_BLOCKED_USER" -> "You have blocked this person."
        said == "CHAT_WRITE_FORBIDDEN" || said == "USER_BANNED_IN_CHANNEL" -> "You aren't allowed to write here."
        wait != null -> "Too many tries. Telegram says: wait ${span(wait)}."
        said == "PHONE_NUMBER_INVALID" -> "Telegram doesn't know this number. Is the country code right?"
        said == "PHONE_NUMBER_BANNED" -> "Telegram has blocked this number. Write to recover@telegram.org."
        said == "PHONE_NUMBER_FLOOD" || said == "PHONE_PASSWORD_FLOOD" -> "Too many tries. Telegram says: try again tomorrow."
        said == "PHONE_CODE_INVALID" || said == "CODE_INVALID" || said == "EMAIL_CODE_INVALID" -> "That code isn't right."
        said == "PHONE_CODE_EXPIRED" -> "That code is too old. Go back and ask for a new one."
        said == "PASSWORD_HASH_INVALID" -> "That password isn't right."
        said.startsWith("API_ID") -> "Telegram doesn't accept this app's api_id."
        else -> "Telegram says: $said"
    }
}

/** Where to look for the login code. */
fun codePlace(type: TdApi.AuthenticationCodeType): String = when (type) {
    is TdApi.AuthenticationCodeTypeTelegramMessage -> "Look in Telegram on your other phone or computer. The code is in the chat named Telegram."
    is TdApi.AuthenticationCodeTypeSms, is TdApi.AuthenticationCodeTypeSmsWord, is TdApi.AuthenticationCodeTypeSmsPhrase ->
        "Telegram sent it in a text message."
    is TdApi.AuthenticationCodeTypeCall -> "Telegram calls you and says the code."
    is TdApi.AuthenticationCodeTypeMissedCall -> "Telegram calls you and hangs up. The code is the last ${type.length} digits of that number."
    is TdApi.AuthenticationCodeTypeFragment -> "The code is on fragment.com, where you got this number."
    else -> "Telegram sent it in a way this app can't read. Use a QR code instead."
}

/** How many digits or letters the code has, or 0. */
fun codeLength(type: TdApi.AuthenticationCodeType): Int = when (type) {
    is TdApi.AuthenticationCodeTypeTelegramMessage -> type.length
    is TdApi.AuthenticationCodeTypeSms -> type.length
    is TdApi.AuthenticationCodeTypeCall -> type.length
    is TdApi.AuthenticationCodeTypeMissedCall -> type.length
    is TdApi.AuthenticationCodeTypeFragment -> type.length
    else -> 0
}

/** Digits with a plus sign, or null if it can't be a phone number. */
fun phoneNumber(typed: String): String? = typed.filter { it in '0'..'9' }.takeIf { it.length in 7..15 }?.let { "+$it" }
