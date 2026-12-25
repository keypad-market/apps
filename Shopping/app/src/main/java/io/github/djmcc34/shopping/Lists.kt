package io.github.djmcc34.shopping

/** [quantity] 0 means none was given. */
class Item(var name: String, var quantity: Int = 0, var checked: Boolean = false)

const val MAX_QUANTITY = 99
private const val MAX_KNOWN = 200

/** Unchecked items always come before checked ones. */
class ShoppingList(var name: String) {
    val items = ArrayList<Item>()
    /** Names picked by hand for quick adding, in alphabetical order. */
    val regulars = ArrayList<String>()
    /** Names used before, latest first, for suggestions. */
    val known = ArrayList<String>()

    private val open get() = items.count { !it.checked }

    private fun same(a: String, b: String) = a.equals(b, ignoreCase = true)

    /** Adds below the other unchecked items and returns the index. An item already there is reused. */
    fun add(name: String): Int {
        remember(name)
        val old = items.find { same(it.name, name) }
        if (old != null) {
            if (old.checked) toggle(items.indexOf(old))
            return items.indexOf(old)
        }
        items.add(open, Item(name))
        return open - 1
    }

    fun rename(index: Int, name: String) {
        items[index].name = name
        remember(name)
    }

    private fun remember(name: String) {
        known.removeAll { same(it, name) }
        known.add(0, name)
        if (known.size > MAX_KNOWN) known.removeAt(known.lastIndex)
    }

    /** Checked items go to the very bottom, unchecked ones back below the other unchecked ones. */
    fun toggle(index: Int) {
        val item = items.removeAt(index)
        item.checked = !item.checked
        items.add(if (item.checked) items.size else open, item)
    }

    /** Moves by one place, but not past the line between unchecked and checked items. Returns the new index. */
    fun move(index: Int, by: Int): Int {
        val to = index + by
        if (to !in items.indices || items[to].checked != items[index].checked) return index
        items.add(to, items.removeAt(index))
        return to
    }

    fun changeQuantity(index: Int, by: Int) {
        val item = items[index]
        item.quantity = (item.quantity + by).coerceIn(0, MAX_QUANTITY)
    }

    fun clearChecked() = items.removeAll { it.checked }

    fun isRegular(name: String) = regulars.any { same(it, name) }

    fun toggleRegular(name: String) {
        if (!regulars.removeAll { same(it, name) }) regulars += name
        regulars.sortBy { it.lowercase() }
    }

    /** Names that start with the typed text, then ones with a later word that does; regulars first. */
    fun suggest(typed: String, count: Int): List<String> {
        if (typed.isBlank()) return emptyList()
        val names = (regulars + known).distinctBy { it.lowercase() }.filter { !same(it, typed.trim()) }
        val (starting, others) = names.partition { it.startsWith(typed.trim(), ignoreCase = true) }
        return (starting + others.filter { it.contains(" " + typed.trim(), ignoreCase = true) }).take(count)
    }
}

/** All lists. Plain Kotlin, so it can be unit tested. There is always at least one list. */
class Lists(val all: ArrayList<ShoppingList>, var current: Int = 0) {
    val list get() = all[current]

    fun add(name: String) {
        all += ShoppingList(name)
        current = all.lastIndex
    }

    fun deleteCurrent() {
        if (all.size == 1) return
        all.removeAt(current)
        current = minOf(current, all.lastIndex)
    }

    /**
     * One line per entry, marked by its first letter, with the name last as it may hold anything but a line break.
     * The first line is never empty and the last is a fixed word, as preferences spoil trailing line breaks.
     */
    fun save() = buildList {
        add("$current")
        for (list in all) {
            add("L${list.name}")
            for (i in list.items) add("I${i.quantity};${if (i.checked) 1 else 0};${i.name}")
            for (r in list.regulars) add("R$r")
            for (k in list.known) add("K$k")
        }
        add("end")
    }.joinToString("\n")

    companion object {
        /** Null if the text is not a valid save. */
        fun load(saved: String): Lists? = runCatching {
            val lines = saved.split("\n")
            require(lines.last() == "end")
            val all = ArrayList<ShoppingList>()
            for (line in lines.subList(1, lines.lastIndex)) {
                val value = line.substring(1)
                when (line[0]) {
                    'L' -> all += ShoppingList(value)
                    'I' -> {
                        val (quantity, checked, name) = value.split(";", limit = 3)
                        all.last().items += Item(name, quantity.toInt(), checked == "1")
                    }
                    'R' -> all.last().regulars += value
                    'K' -> all.last().known += value
                    else -> error("unknown line")
                }
            }
            Lists(all, lines[0].toInt().also { require(it in all.indices) })
        }.getOrNull()
    }
}
