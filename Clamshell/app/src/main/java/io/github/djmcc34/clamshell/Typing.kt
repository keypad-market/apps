package io.github.djmcc34.clamshell

/** Letters on the number keys, as on old phones: pressing again soon takes the next one. No capitals of its own, no guessing. */
class MultiTap(private val patience: Long = 1000) {
    enum class Mode(val label: String) { SMALL("abc"), CAPITALS("ABC"), DIGITS("123") }

    var mode = Mode.SMALL
    private var key = -1
    private var turn = 0
    private var last = 0L
    private var replaced = "" // the letter that the last press changed into the next one

    /** The letter that may still change, if there is one. */
    val pending: Char? get() = if (key < 0) null else letters(key)[turn]
    val choices: String get() = if (key < 0) "" else letters(key)

    private fun letters(key: Int) = if (mode == Mode.CAPITALS) LETTERS[key].uppercase() else LETTERS[key]

    /** Digit [digit] was pressed. Gives what is certain now: the letter before, or the key itself where it has only one meaning. */
    fun press(digit: Int, now: Long): String {
        if (mode == Mode.DIGITS) return digit.toString()
        val before = finish(now)
        if (digit == key) {
            replaced = pending.toString()
            turn = (turn + 1) % LETTERS[key].length
            last = now
            return before
        }
        val done = before + take()
        if (digit == 0) return "$done "
        replaced = ""
        key = digit
        turn = 0
        last = now
        return done
    }

    /** The key is held down: it was meant as a digit, so the letter from before stays as it was. */
    fun hold(digit: Int): String {
        key = -1
        return (replaced + digit).also { replaced = "" }
    }

    /** Gives the letter if it has been waiting long enough. */
    fun finish(now: Long) = if (key >= 0 && now - last >= patience) take() else ""

    /** Gives the letter that was waiting, at once. */
    fun take(): String = (pending?.toString() ?: "").also { key = -1 }

    /** Forgets the waiting letter; false when there was none. */
    fun cancel() = (key >= 0).also { key = -1 }

    fun nextMode() {
        mode = Mode.entries[(mode.ordinal + 1) % Mode.entries.size]
    }

    companion object {
        val LETTERS = listOf(" ", "-./_~:@", "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz")
    }
}

/** What Ctrl and [c] send together, or null if nothing does. */
fun ctrl(c: Char): Char? = when (c) {
    in 'a'..'z' -> c - 'a' + 1
    in '@'..'_' -> c - '@'
    ' ' -> 0
    '?' -> 127
    '/' -> 31
    else -> null
}?.toChar()

/** One key of the pages that * opens. [send] is typed as it is; else [special] says what it does. */
class Extra(val label: String, val send: String = "", val special: Special? = null)
enum class Special { CTRL, ALT, HOME, END, UP, DOWN, LEFT, RIGHT, PAGE_UP, PAGE_DOWN, DELETE, INSERT, F1, F2, F3, F4, F5, F6, F7, F8, F9, F10 }

/** Each page has ten keys, laid out as 1 to 9 and 0 on the phone. */
val PAGES: List<Pair<String, List<Extra>>> = listOf(
    "Keys" to listOf(
        Extra("Tab", "\t"), Extra("^C stop", "\u0003"), Extra("Esc", "\u001b"),
        Extra("Ctrl +", special = Special.CTRL), Extra("^D end", "\u0004"), Extra("Alt +", special = Special.ALT),
        Extra("Home", special = Special.HOME), Extra("^R find", "\u0012"), Extra("End", special = Special.END), Extra("^U clear", "\u0015"),
    ),
    "Symbols" to "|/-~$*>&;\\".map { Extra(it.toString(), it.toString()) },
    "Symbols 2" to "\"'`()#[]?!".map { Extra(it.toString(), it.toString()) },
    "Symbols 3" to "{}<=+%^,:@".map { Extra(it.toString(), it.toString()) },
    "Moving" to listOf(
        Extra("Insert", special = Special.INSERT), Extra("↑", special = Special.UP), Extra("Page ↑", special = Special.PAGE_UP),
        Extra("←", special = Special.LEFT), Extra("Enter", "\r"), Extra("→", special = Special.RIGHT),
        Extra("Delete", special = Special.DELETE), Extra("↓", special = Special.DOWN), Extra("Page ↓", special = Special.PAGE_DOWN), Extra("^Z pause", "\u001a"),
    ),
    "F keys" to listOf(Special.F1, Special.F2, Special.F3, Special.F4, Special.F5, Special.F6, Special.F7, Special.F8, Special.F9, Special.F10).map { Extra(it.name, special = it) },
)
