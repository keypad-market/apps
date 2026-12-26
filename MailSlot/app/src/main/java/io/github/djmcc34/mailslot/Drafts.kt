package io.github.djmcc34.mailslot

import java.io.File
import java.io.IOException

/** What is known about sending a message. FAILED surely didn't go out; MAYBE may have, so it is never sent again by itself. */
enum class State { DRAFT, SENDING, MAYBE, FAILED }

data class Draft(
    val id: Long, val account: Int, val to: String = "", val subject: String = "", val body: String = "", val quote: String = "",
    val inReplyTo: String = "", val references: String = "", val messageId: String = "", val state: State = State.DRAFT, val changed: Long = 0,
) {
    val isReply get() = inReplyTo.isNotEmpty() || quote.isNotEmpty()
}

/**
 * Messages that are being written or couldn't be sent, a text file for each, and a folder with the files that go with it.
 * Only the owner or a successful sending removes them.
 */
class Drafts(private val dir: File) {
    init {
        // The app was closed while sending, and nobody knows how that ended.
        all().filter { it.state == State.SENDING }.forEach { save(it.copy(state = State.MAYBE)) }
        // A draft goes before its folder, so this is what an interrupted removal left.
        dir.listFiles().orEmpty().filter { it.isDirectory && !File(dir, "${it.name}.txt").exists() }.forEach { it.deleteRecursively() }
    }

    private fun file(id: Long) = File(dir, "$id.txt")

    @Synchronized
    fun all(): List<Draft> = dir.listFiles().orEmpty().filter { it.name.endsWith(".txt") }.mapNotNull { read(it) }.sortedByDescending { it.changed }

    fun of(a: Account) = all().filter { it.account == a.id }

    fun get(id: Long): Draft? = read(file(id))

    fun newId(): Long = maxOf(System.currentTimeMillis(), (all().maxOfOrNull { it.id } ?: 0) + 1)

    private fun read(f: File): Draft? {
        val rows = try {
            f.readText().split('\n')
        } catch (_: IOException) {
            return null
        }
        if (rows[0] != VERSION) return null
        val v = rows.drop(1).map(::unescape)
        return try {
            Draft(f.name.removeSuffix(".txt").toLong(), v[0].toInt(), v[1], v[2], v[3], v[4], v[5], v[6], v[7], State.valueOf(v[8]), v[9].toLong())
        } catch (_: RuntimeException) {
            null
        }
    }

    @Synchronized
    fun save(d: Draft) {
        dir.mkdirs()
        val rows = listOf(d.account, d.to, d.subject, d.body, d.quote, d.inReplyTo, d.references, d.messageId, d.state, d.changed)
        writeSafely(file(d.id), (listOf(VERSION) + rows.map { escape(it.toString()) }).joinToString("\n"))
    }

    /** False when it is being sent already, so that pressing twice can't send twice. */
    @Synchronized
    fun startSending(d: Draft): Boolean {
        if (get(d.id)?.state == State.SENDING) return false
        save(d.copy(state = State.SENDING))
        return true
    }

    @Synchronized
    fun remove(id: Long) {
        file(id).delete()
        folder(id).deleteRecursively()
    }

    private fun folder(id: Long) = File(dir, "$id")

    fun files(id: Long): List<File> = folder(id).listFiles().orEmpty().sortedBy { it.name }

    /** Moves a finished [copy] to the draft. The original may be changed or deleted before the message goes out. */
    @Synchronized
    fun addFile(id: Long, copy: File, name: String) {
        val folder = folder(id).apply { mkdirs() }
        val wanted = File(safeName(name))
        val free = generateSequence(2) { it + 1 }.map { File(folder, "${wanted.nameWithoutExtension} ($it).${wanted.extension}".trimEnd('.')) }
        val place = (sequenceOf(File(folder, wanted.name)) + free).first { !it.exists() }
        if (!copy.renameTo(place)) throw IOException()
    }

    private companion object {
        const val VERSION = "draft1"
    }
}
