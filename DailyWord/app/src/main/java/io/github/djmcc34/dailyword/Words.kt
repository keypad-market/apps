package io.github.djmcc34.dailyword

const val LETTERS = 5
const val TRIES = 6

enum class Mark { MISS, PRESENT, HIT }

/** Exact spots are taken first; each remaining answer letter can then explain only one guess letter. */
fun score(guess: String, answer: String): List<Mark> {
    val left = answer.toMutableList()
    val marks = MutableList(guess.length) { Mark.MISS }
    for (i in guess.indices) if (guess[i] == answer[i]) {
        marks[i] = Mark.HIT
        left -= guess[i]
    }
    for (i in guess.indices) if (marks[i] != Mark.HIT && left.remove(guess[i])) marks[i] = Mark.PRESENT
    return marks
}

/** The list is already shuffled, so walking it by date gives every phone the same word with no repeats. */
fun dailyAnswer(answers: List<String>, epochDay: Long) = answers[Math.floorMod(epochDay, answers.size.toLong()).toInt()]

/** Letters typed by multi-tap. The last one keeps cycling until it locks in. */
class Typing(text: String = "") {
    var text = text
        private set
    private var key = -1
    private var tappedAt = 0L

    /** The letters being cycled, or null if the last letter is locked in. */
    fun cycling(now: Long) = if (key >= 0 && now - tappedAt < LOCK_MS) KEYS[key] else null

    fun tap(digit: Int, now: Long) {
        val letters = KEYS[digit]
        if (cycling(now) == letters) {
            text = text.dropLast(1) + letters[(letters.indexOf(text.last()) + 1) % letters.length]
        } else {
            lock()
            if (text.length == LETTERS) return
            text += letters[0]
            key = digit
        }
        tappedAt = now
    }

    fun lock() {
        key = -1
    }

    fun delete() {
        text = text.dropLast(1)
        lock()
    }

    companion object {
        const val LOCK_MS = 1000L
        val KEYS = listOf("", "", "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz")
    }
}

/** One puzzle. [day] is the epoch day of a daily word, or [PRACTICE]. */
class Round(val answer: String, val day: Long, val guesses: MutableList<String> = ArrayList(), var typing: Typing = Typing()) {
    val won get() = guesses.lastOrNull() == answer
    val over get() = won || guesses.size == TRIES

    /** Enters the typed word. The caller has checked that it is a real word. */
    fun enter() {
        guesses += typing.text
        typing = Typing()
    }

    /** The best mark each guessed letter has earned. */
    fun letters(): Map<Char, Mark> = buildMap {
        for (guess in guesses) score(guess, answer).forEachIndexed { i, mark ->
            this[guess[i]] = maxOf(mark, this[guess[i]] ?: Mark.MISS)
        }
    }

    fun save() = "$answer;$day;${guesses.joinToString(",")};${typing.text}"

    companion object {
        const val PRACTICE = -1L

        fun load(saved: String): Round? = runCatching {
            val (answer, day, guesses, typed) = saved.split(";")
            require(answer.length == LETTERS)
            val list = guesses.split(",").filter { it.isNotEmpty() }
            require(list.size <= TRIES && list.all { it.length == LETTERS } && typed.length <= LETTERS)
            Round(answer, day.toLong(), list.toMutableList(), Typing(typed))
        }.getOrNull()
    }
}

/** Results of daily words only. */
class Stats {
    /** Wins by number of tries, first is 1 try. */
    val wins = IntArray(TRIES)
    var losses = 0
        private set
    var bestStreak = 0
        private set
    private var streak = 0
    private var lastDay = Long.MIN_VALUE

    /** Zero as soon as a day has been missed. */
    fun streak(today: Long) = if (lastDay >= today - 1) streak else 0

    /** A day counts once, even if the phone's clock is set back and it is played again. */
    fun record(round: Round) {
        if (round.day <= lastDay) return
        if (round.won) {
            wins[round.guesses.size - 1]++
            streak = if (lastDay == round.day - 1) streak + 1 else 1
        } else {
            losses++
            streak = 0
        }
        bestStreak = maxOf(bestStreak, streak)
        lastDay = round.day
    }

    fun save() = (wins.toList() + listOf(losses, bestStreak, streak, lastDay)).joinToString(";")

    companion object {
        fun load(saved: String): Stats? = runCatching {
            val f = saved.split(";")
            Stats().apply {
                for (i in 0 until TRIES) wins[i] = f[i].toInt()
                losses = f[TRIES].toInt()
                bestStreak = f[TRIES + 1].toInt()
                streak = f[TRIES + 2].toInt()
                lastDay = f[TRIES + 3].toLong()
            }
        }.getOrNull()
    }
}
