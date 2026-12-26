package io.github.djmcc34.ziptie

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.BitSet
import java.util.Random
import java.util.zip.CRC32
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private const val LOTS = Long.MAX_VALUE / 4

class ArchiveTest {
    private val home: File = Files.createTempDirectory("ziptie").toFile()
    private val out = File(home, "phone/Download/out")

    @After
    fun clean() {
        home.deleteRecursively()
    }

    // === SECTION: Help for the tests ===

    private fun real(name: String) = File(home, name).apply { writeBytes(ArchiveTest::class.java.getResourceAsStream("/$name")!!.use { it.readBytes() }) }

    private fun open(file: File) = openArchive(file) { throw AssertionError("native") }

    private fun file(name: String, data: ByteArray) = File(home, name).apply { writeBytes(data) }

    private fun why(work: () -> Unit): Why {
        try {
            work()
        } catch (e: Trouble) {
            return e.why
        }
        throw AssertionError("Nothing wrong")
    }

    private fun all(file: File, how: Existing = Existing.KEEP_BOTH, room: Long = LOTS, stopped: () -> Boolean = { false }): Report {
        val archive = open(file)
        val items = list(archive).items
        return extract(archive, items, out, existing(items, out), how, room, stopped)
    }

    private fun found(folder: File = out) = folder.walk().filter { it.isFile }.map { it.relativeTo(folder).invariantSeparatorsPath }.toSortedSet()

    /** Nothing may be anywhere but in [out]. */
    private fun nothingElse(vararg allowed: File) =
        assertEquals(allowed.map { it.name }.toSet(), home.walk().filter { it.isFile && !it.startsWith(out) }.map { it.name }.toSet())

    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            for ((name, data) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private fun ByteArray.find(what: Int, from: Int = 0) = (from..size - 4).first { le(it, 4) == what.toLong() and 0xFFFFFFFFL }

    private fun ByteArray.set(at: Int, value: Long, n: Int) = apply { for (i in 0 until n) this[at + i] = (value shr 8 * i).toByte() }

    private fun block(name: String, size: Long, type: Char = '0', link: String = ""): ByteArray {
        val block = ByteArray(512)
        fun put(at: Int, s: String) = s.toByteArray().copyInto(block, at)
        put(0, name)
        put(124, size.toString(8).padStart(11, '0'))
        block[156] = type.code.toByte()
        put(157, link)
        put(257, "ustar")
        put(263, "00")
        put(148, "        ")
        put(148, block.sumOf { it.toInt() and 255 }.toString(8).padStart(6, '0') + "\u0000")
        return block
    }

    private fun tar(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().apply {
        for ((name, data) in files) {
            write(block(name, data.size.toLong()))
            write(data.copyOf((data.size + 511) / 512 * 512))
        }
        write(ByteArray(1024))
    }.toByteArray()

    private fun gz(data: ByteArray) = ByteArrayOutputStream().also { bytes -> GZIPOutputStream(bytes).use { it.write(data) } }.toByteArray()

    // === SECTION: Archives made by other programs ===

    private val long = "box/sub/" + "long".repeat(40) + ".txt"

    @Test
    fun readsWhatOtherProgramsMake() {
        val numbers = (1..3000).joinToString("") { "$it\n" }
        for (name in listOf("gnu.tar", "pax.tar", "bsd.tar.gz", "seven.zip")) {
            out.deleteRecursively()
            val report = all(real(name))
            assertNull(name, report.trouble)
            assertEquals(name, 0, report.failed.size)
            assertEquals(name, sortedSetOf("box/a.txt", "box/sub/café ü.txt", "box/sub/numbers.txt", long), found())
            assertEquals(numbers, File(out, "box/sub/numbers.txt").readText())
            assertTrue(name, File(out, "box/empty").isDirectory)
        }
        out.deleteRecursively()
        all(real("ustar.tar"))
        assertEquals(numbers, File(out, "box/sub/numbers.txt").readText())
    }

    @Test
    fun readsOnePackedFile() {
        val archive = open(real("numbers.txt.gz"))
        val item = list(archive).items.single()
        assertEquals("numbers.txt", item.path)
        assertEquals(13893L, item.size)
        all(File(home, "numbers.txt.gz"))
        assertEquals(13893L, File(out, "numbers.txt").length())
    }

    @Test
    fun saysWhyNot() {
        assertEquals(Why.PASSWORD, why { list(open(real("locked.zip"))) })
        assertEquals(Why.PASSWORD, why { open(real("rar4_encrypted_filenames.rar")) })
        assertEquals(Why.PASSWORD, why { open(real("rar5_encrypted_filenames.rar")) })
        assertEquals(Why.SPLIT, why { open(real("test_rar_multivolume_single_file.part1.rar")) })
        assertEquals(Why.SPLIT, why { open(real("rar5_split.part01.rar")) })
        assertEquals(Why.SPLIT, why { open(real("split.7z.001")) })
        assertEquals(Why.SPLIT, why { open(file("x.zip.002", ByteArray(700) { 7 })) })
        assertEquals(Why.SPLIT, why { open(file("x.z01", byteArrayOf(0x50, 0x4B, 7, 8) + ByteArray(600))) })
        assertEquals(Why.NOT_ARCHIVE, why { open(file("x.zip", "not a zip at all".toByteArray())) })
        assertEquals(Why.NOT_ARCHIVE, why { open(file("empty.rar", ByteArray(0))) })
        assertEquals(listOf("box/sub/numbers.txt" to Why.UNSUPPORTED), all(real("deflate64.zip")).failed)
        for (name in listOf("rar.rar", "rar5_stored.rar", "rar5_multiple_files.rar", "small.7z")) {
            val native = object : Archive {
                override fun walk(wanted: BitSet, stopped: () -> Boolean, each: (Item, java.io.InputStream) -> Unit) = Unit
            }
            assertTrue(name, openArchive(real(name)) { native } === native)
        }
    }

    // === SECTION: Names that lead elsewhere, and links ===

    @Test
    fun keepsNamesInside() {
        for (bad in listOf("../a", "a/../../b", "/etc/x", "\\x", "C:\\x", "c:x", "..", ".", "", "a/..", "a\\..\\..\\b", "a\u0000b", "x/. ./y", "a/.. /b", "n".repeat(300)))
            assertNull(bad, safePath(bad))
        assertEquals("a/b.txt", safePath("./a//b.txt"))
        assertEquals("a/b", safePath("a\\b\\"))
        assertEquals("..a/b..c", safePath("..a/b..c"))
        assertEquals("a_b_.txt", diskName("a:b?.txt"))
    }

    @Test
    fun blocksPathsThatEscape() {
        val names = listOf("../../escaped.txt", "/escaped.txt", "good/../../escaped.txt", "..\\..\\escaped.txt", "C:\\escaped.txt")
        val data = "x".toByteArray()
        for (archive in listOf(
            file("bad.zip", zip(*names.map { it to data }.toTypedArray(), "ok.txt" to data)),
            file("bad.tar", tar(*names.map { it to data }.toTypedArray(), "ok.txt" to data)),
            file("bad.tgz", gz(tar(*names.map { it to data }.toTypedArray(), "ok.txt" to data))),
        )) {
            out.deleteRecursively()
            assertEquals(names.size, list(open(archive)).unsafe)
            assertEquals(1, all(archive).done)
            assertEquals(sortedSetOf("ok.txt"), found())
        }
        nothingElse(File("bad.zip"), File("bad.tar"), File("bad.tgz"))
    }

    @Test
    fun skipsLinks() {
        // A link to a folder outside, and then a file through it.
        val tar = block("way", 0, '2', "/sdcard") + block("hard", 0, '1', "/etc/hosts") + block("device", 0, '3') + tar("way/in.txt" to "x".toByteArray())
        val file = file("links.tar", tar)
        assertEquals(3, list(open(file)).links)
        all(file)
        assertEquals(sortedSetOf("way/in.txt"), found())
        assertFalse(Files.isSymbolicLink(File(out, "way").toPath()))

        val zip = zip("way" to "/sdcard".toByteArray(), "b.txt" to "x".toByteArray())
        val at = zip.find(0x02014B50)
        zip[at + 5] = 3 // made on Unix
        zip.set(at + 38, 0xA1FFL shl 16, 4)
        out.deleteRecursively()
        assertEquals(1, list(open(file("links.zip", zip))).links)
        all(File(home, "links.zip"))
        assertEquals(sortedSetOf("b.txt"), found())
    }

    // === SECTION: Bombs ===

    @Test
    fun refusesWhatDoesNotFit() {
        val zeros = file("zeros.zip", zip("zeros" to ByteArray(5_000_000)))
        assertTrue(zeros.length() < 10_000)
        assertEquals(Why.NO_SPACE, why { all(zeros, room = 1_000_000) })
        assertTrue(found().isEmpty())
        // This one doesn't tell its size before.
        val packed = file("zeros.gz", gz(ByteArray(5_000_000)).also { it.set(it.size - 4, 10, 4) })
        assertEquals(Why.NO_SPACE, all(packed, room = 1_000_000).trouble?.why)
        assertTrue(found().isEmpty())
        // More than Long can hold in all.
        val block = block("big", 0)
        block[124] = 0x80.toByte()
        for (i in 128..135) block[i] = if (i == 128) 0x7F else -1
        "        ".toByteArray().copyInto(block, 148)
        (block.sumOf { it.toInt() and 255 }.toString(8).padStart(6, '0') + "\u0000").toByteArray().copyInto(block, 148)
        assertEquals(Why.DAMAGED, why { list(open(file("big.tar", block + block))) })
    }

    @Test
    fun stopsFilesThatAreLargerThanTheySay() {
        val bytes = zip("zeros" to ByteArray(3_000_000), "ok" to ByteArray(10))
        bytes.set(bytes.find(0x02014B50) + 24, 1000, 4)
        val report = all(file("liar.zip", bytes))
        assertEquals(listOf("zeros" to Why.DAMAGED), report.failed)
        assertEquals(sortedSetOf("ok"), found())
    }

    @Test
    fun refusesFilesThatShareTheirData() {
        val bytes = zip("one" to ByteArray(100_000), "two" to ByteArray(100_000))
        val second = bytes.find(0x02014B50, bytes.find(0x02014B50) + 4)
        bytes.set(second + 42, 0, 4)
        assertEquals(Why.DAMAGED, why { list(open(file("shared.zip", bytes))) })
    }

    @Test
    fun refusesTooManyFiles() {
        val many = Array(MAX_FILES + 1) { "$it" to ByteArray(0) }
        assertEquals(Why.TOO_MANY, why { list(open(file("many.zip", zip(*many)))) })
        assertEquals(Why.TOO_MANY, why { list(open(file("many.tgz", gz(tar(*many))))) })
        assertEquals(MAX_FILES, list(open(file("fits.zip", zip(*many.copyOf(MAX_FILES).requireNoNulls())))).items.size)
    }

    // === SECTION: Damage ===

    @Test
    fun noticesDamage() {
        val data = ByteArray(50_000) { (it * 31 % 251).toByte() }
        val bytes = zip("bad" to data, "good" to data)
        bytes[200] = (bytes[200] + 1).toByte()
        val report = all(file("damaged.zip", bytes))
        assertEquals(listOf("bad" to Why.DAMAGED), report.failed)
        assertArrayEquals(data, File(out, "good").readBytes())
        assertEquals(sortedSetOf("good"), found())
        out.deleteRecursively()
        val cut = tar("a" to data, "b" to data).copyOf(80_000)
        assertEquals(Why.DAMAGED, why { list(open(file("cut.tar", cut))) })
        assertEquals(Why.DAMAGED, why { list(open(file("cut.tgz", gz(tar("a" to data)).let { it.copyOf(it.size / 2) }))) })
    }

    /** Whatever is in a file, the app may only say that something is wrong with it. */
    @Test
    fun survivesRandomDamage() {
        val random = Random(1)
        val good = listOf("gnu.tar", "pax.tar", "bsd.tar.gz", "seven.zip", "numbers.txt.gz", "locked.zip").map { real(it).readBytes() }
        repeat(1500) { round ->
            val bytes = good[round % good.size].let { if (random.nextInt(4) == 0) it.copyOf(random.nextInt(it.size)) else it.clone() }
            if (bytes.isNotEmpty()) repeat(1 + random.nextInt(8)) {
                // The headers matter most: at the start, and in a zip at the end.
                val at = if (random.nextBoolean()) random.nextInt(minOf(1024, bytes.size)) else bytes.size - 1 - random.nextInt(minOf(1024, bytes.size))
                bytes[at] = random.nextInt(256).toByte()
            }
            val file = file("random", bytes)
            out.deleteRecursively()
            try {
                all(file, room = 10_000_000)
            } catch (_: Trouble) {
            } catch (e: Throwable) {
                file.copyTo(File("build/failed-archive"), true)
                throw AssertionError("Round $round", e)
            }
            file.delete()
            nothingElse(*home.listFiles()!!.filter { it.isFile }.toTypedArray())
            assertFalse(out.walk().any { it.name.startsWith(".ziptie") })
        }
    }

    // === SECTION: RAR and 7z through the pipe ===

    private fun pipe(write: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()

    private fun DataOutputStream.entry(name: String, size: Long, kind: Int = 0, locked: Int = 0) {
        write(byteArrayOf(1, kind.toByte(), locked.toByte()))
        writeLong(size)
        writeUTF(name)
    }

    private fun DataOutputStream.data(bytes: ByteArray) {
        write(2)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataOutputStream.end(tag: Int, words: String) {
        write(byteArrayOf(tag.toByte(), 0))
        if (tag == 5) write(0)
        writeUTF(words)
    }

    private fun wire(bytes: ByteArray): Report {
        val archive = WireArchive { ByteArrayInputStream(bytes) }
        val items = listOf("a", "b", "c").mapIndexed { i, name -> Item(i, name, 3, Kind.FILE) }
        return extract(archive, items, out, emptySet(), Existing.KEEP_BOTH, 1_000_000)
    }

    @Test
    fun readsThePipe() {
        val abc = "abc".toByteArray()
        val report = wire(pipe {
            entry("a", 3)
            data(abc)
            write(3)
            entry("b", 3)
            data(abc)
            end(4, "File CRC error")
            entry("c", 3)
            data(abc.copyOf(1))
            data(abc.copyOfRange(1, 3))
            write(3)
            write(6)
        })
        assertNull(report.trouble)
        assertEquals(2, report.done)
        assertEquals(listOf("b" to Why.DAMAGED), report.failed)
        assertEquals("abc", File(out, "c").readText())
    }

    @Test
    fun doesNotTrustThePipe() {
        val abc = "abc".toByteArray()
        // The other process ended in the middle.
        assertEquals(Why.DIED, wire(pipe {
            entry("a", 3)
            data(abc)
            write(3)
            entry("b", 3)
            data(abc)
        }).trouble?.why)
        assertEquals(sortedSetOf("a"), found())
        assertEquals(Why.TOO_LARGE, wire(pipe { end(5, "Declared dictionary size is not supported") }).trouble?.why)
        assertEquals(Why.OLD_SOLID, wire(pipe { end(5, "RAR solid archive support unavailable") }).trouble?.why)
        assertEquals(Why.DAMAGED, wire(pipe { write(99) }).trouble?.why)
        assertEquals(Why.DAMAGED, wire(pipe {
            entry("a", 3)
            write(2)
            writeInt(-5)
        }).trouble?.why)
        // More data than the size it told, and a name that leads elsewhere.
        out.deleteRecursively()
        assertEquals(listOf("a" to Why.DAMAGED), wire(pipe {
            entry("a", 3)
            data(ByteArray(500))
            write(3)
            entry("../../b", 3)
            data(abc)
            write(3)
            write(6)
        }).failed)
        assertTrue(found().isEmpty())
        nothingElse()
    }

    // === SECTION: Files that are already there ===

    @Test
    fun neverReplacesUnasked() {
        val file = file("a.zip", zip("map.txt" to "new".toByteArray(), "b.txt" to "b".toByteArray()))
        out.mkdirs()
        val old = File(out, "map.txt").apply { writeText("old") }
        assertEquals(1, all(file, Existing.SKIP).skipped)
        assertEquals("old", old.readText())
        all(file, Existing.KEEP_BOTH)
        assertEquals("old", old.readText())
        assertEquals("new", File(out, "map (2).txt").readText())
        all(file, Existing.REPLACE)
        assertEquals("new", old.readText())

        // Not known before: it appeared after the question, so it stays.
        old.writeText("mine")
        val archive = open(file)
        extract(archive, list(archive).items, out, emptySet(), Existing.REPLACE, LOTS)
        assertEquals("mine", old.readText())
    }

    @Test
    fun keepsTheOldFileWhenTheNewOneIsDamaged() {
        val bytes = zip("map.txt" to ByteArray(5000) { it.toByte() })
        bytes[60] = (bytes[60] + 1).toByte()
        out.mkdirs()
        File(out, "map.txt").writeText("old")
        assertEquals(1, all(file("a.zip", bytes), Existing.REPLACE).failed.size)
        assertEquals("old", File(out, "map.txt").readText())
        assertEquals(sortedSetOf("map.txt"), found())
    }

    @Test
    fun keepsBothOfTheSameNameInOneArchive() {
        all(file("twice.tar", tar("a.txt" to "1".toByteArray(), "a.txt" to "2".toByteArray())))
        assertEquals("1", File(out, "a.txt").readText())
        assertEquals("2", File(out, "a (2).txt").readText())
    }

    @Test
    fun stops() {
        var asked = 0
        val report = all(file("a.tar", tar("a" to ByteArray(300_000), "b" to ByteArray(300_000))), stopped = { ++asked > 12 })
        assertEquals(Why.STOPPED, report.trouble?.why)
        assertFalse(home.walk().any { it.name.startsWith(".ziptie") })
    }

    // === SECTION: Lists, zips and deleting ===

    @Test
    fun listsFolders() {
        val items = list(open(real("seven.zip"))).items
        assertEquals(listOf("box"), nodes(items, "").map { it.name })
        assertEquals(4, nodes(items, "")[0].files)
        assertEquals(listOf("empty", "sub", "a.txt"), nodes(items, "box").map { it.name })
        assertEquals(3, itemsOf(items, nodes(items, "box").filter { it.name == "sub" }).count { it.kind == Kind.FILE })
        assertEquals("holiday", baseName("holiday.tar.gz"))
        assertEquals("a (3).tar", free(File(home, "a.tar").also { it.createNewFile(); File(home, "a (2).tar").createNewFile() }).name)
    }

    @Test
    fun makesZips() {
        val folder = File(home, "my").apply { mkdirs() }
        File(folder, "sub/deep").mkdirs()
        File(folder, "sub/ä.txt").writeText("hello")
        File(folder, "one.bin").writeBytes(ByteArray(200_000) { (it % 7).toByte() })
        val zip = File(folder, "new.zip")
        compress(listOf(File(folder, "sub"), File(folder, "one.bin")), zip, LOTS)
        ZipFile(zip).use { assertEquals(setOf("sub/", "sub/deep/", "sub/ä.txt", "one.bin"), it.entries().toList().map { e -> e.name }.toSet()) }
        all(zip)
        assertEquals("hello", File(out, "sub/ä.txt").readText())
        // An existing file is never replaced, and nothing half-made stays.
        zip.writeText("mine")
        try {
            compress(listOf(File(folder, "one.bin")), zip, LOTS)
            fail()
        } catch (_: IOException) {
        }
        assertEquals("mine", zip.readText())
        assertEquals(Why.STOPPED, why { compress(listOf(File(folder, "one.bin")), File(folder, "x.zip"), LOTS, { true }) })
        val noise = File(folder, "noise").apply { writeBytes(ByteArray(400_000).also { Random(1).nextBytes(it) }) }
        assertEquals(Why.NO_SPACE, why { compress(listOf(noise), File(folder, "x.zip"), 1000) })
        assertEquals(setOf("sub", "one.bin", "new.zip", "noise"), folder.list()!!.toSet())
    }

    @Test
    fun deletesOnlyWhatIsAsked() {
        val folder = File(home, "gone/sub").apply { mkdirs() }
        File(folder, "a").writeText("a")
        val other = File(home, "stays").apply { writeText("x") }
        assertEquals(0, delete(listOf(File(home, "gone"))))
        assertFalse(File(home, "gone").exists())
        assertTrue(other.exists())
    }

    @Test
    fun readsLargeZipNumbers() {
        // The same zip with its numbers moved to the places for large ones.
        val bytes = zip("a.txt" to "hello".toByteArray())
        val list = bytes.find(0x02014B50)
        val end = bytes.find(0x06054B50)
        val record = bytes.copyOfRange(list, end)
        val large = ByteArray(56).set(0, 0x06064B50, 4).set(4, 44, 8).set(24, 1, 8).set(32, 1, 8).set(40, record.size.toLong(), 8).set(48, list.toLong(), 8)
        val locator = ByteArray(20).set(0, 0x07064B50, 4).set(8, end.toLong(), 8).set(16, 1, 4)
        val tail = bytes.copyOfRange(end, bytes.size).set(12, 0xFFFFFFFFL, 4).set(16, 0xFFFFFFFFL, 4)
        all(file("large.zip", bytes.copyOf(list) + record + large + locator + tail))
        assertEquals("hello", File(out, "a.txt").readText())
        assertEquals(0x3610A686L, CRC32().apply { update("hello".toByteArray()) }.value)
    }
}
