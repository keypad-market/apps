package io.github.djmcc34.clamshell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LogicTest {
    private val builtIn = parseCommands(File("src/main/assets/commands.txt").readText())

    private fun MultiTap.type(keys: String): String { // a space waits
        var now = 0L
        val out = StringBuilder()
        for (k in keys) if (k == ' ') { now += 2000; out.append(finish(now)) } else { now += 100; out.append(press(k - '0', now)) }
        return out.append(take()).toString()
    }

    @Test fun multiTap() {
        assertEquals("ls -a", MultiTap().type("5557777012"))
        assertEquals("cd ..", MultiTap().type("2223 0 11 11"))
        assertEquals("aa", MultiTap().type("2 2"))
        assertEquals("a", MultiTap().type("2222")) // round and back
        assertEquals("  ", MultiTap().type("00"))
        val capitals = MultiTap().apply { nextMode() }
        assertEquals("LS", capitals.type("5557777"))
        assertEquals("507", capitals.apply { nextMode() }.type("507"))
        val t = MultiTap()
        assertEquals("", t.press(2, 0))
        assertEquals('a', t.pending)
        assertEquals("2", t.hold(2))
        assertNull(t.pending)
        assertFalse(t.cancel())
        t.press(2, 0)
        assertTrue(t.cancel())
        assertEquals("", t.take())
        // ". 1" on one key: the point stays when the key is then held for its digit.
        t.press(1, 0)
        t.press(1, 100)
        t.press(1, 200)
        assertEquals(".1", t.hold(1))
        t.press(2, 5000)
        assertEquals("2", t.hold(2))
        // A letter that waited goes out first, also when the same key follows late.
        t.press(2, 0)
        assertEquals("a", t.press(2, 5000))
        assertEquals('a', t.pending)
    }

    @Test fun everyAsciiCharacterCanBeTyped() {
        val all = MultiTap.LETTERS.joinToString("") + MultiTap.LETTERS.joinToString("").uppercase() + "0123456789" + PAGES.joinToString("") { p -> p.second.joinToString("") { it.send } }
        assertEquals("", (' '..'~').filter { it !in all }.joinToString(""))
        assertTrue(PAGES.all { it.second.size == 10 })
    }

    @Test fun ctrlKeys() {
        assertEquals('\u0003', ctrl('c'))
        assertEquals('\u001a', ctrl('Z'.lowercaseChar()))
        assertEquals('\u001c', ctrl('\\'))
        assertEquals('\u0000', ctrl(' '))
        assertNull(ctrl('1'))
    }

    @Test fun quoting() {
        assertEquals("notes.txt", quote("notes.txt"))
        assertEquals("'my file'", quote("my file"))
        assertEquals("'it'\\''s'", quote("it's"))
        assertEquals("'\$(rm -rf ~)'", quote("\$(rm -rf ~)"))
        assertEquals("'a;b'", quote("a;b"))
        assertEquals("''", quote(""))
        assertEquals("$'a\\012b\\047'", quote("a\nb'"))
        assertEquals("$'\\003'", quote("\u0003"))
        assertEquals("'ñ ü'", quote("ñ ü"))
        assertEquals("./-rf", quotePath("-rf"))
        assertEquals("~/'my file'", quotePath("~/my file"))
        assertEquals("'~x'", quotePath("~x"))
        assertTrue(listOf("a b", "a\nb", "a\u0003", "a\u009bb", "\r").all { s -> quote(s).none { it < ' ' || it in '\u007f'..'\u009f' } })
    }

    /** Writes build/quotes.sh, which a real shell can run: it prints a line for every value that comes out differently. */
    @Test fun quotesForARealShell() {
        val values = listOf("a b", "it's", "\"x\"", "\$(id)", "`id`", "a;b|c&d", "~", "-n", "*", "!x", "a\nb", "a\tb'c\\d!e", "\u0003\u001b", "ñ 'ü' €", "a\u009bb", "\\", "{a,b}", "#x", "a=b c", "\r", "\$HOME", "😀 x")
        val hex = { s: String -> s.toByteArray().joinToString("") { "%02x".format(it) } }
        File("build").mkdirs()
        File("build/quotes.sh").writeText("c() { h=\$(printf %s \"\$1\" | od -An -tx1 | tr -d ' \\n'); [ \"\$h\" = \"\$2\" ] || echo \"WRONG \$2 \$h\"; }\n" +
            values.joinToString("") { "c ${quote(it)} ${hex(it)}\n" } + "echo ${values.size} checked\n")
    }

    @Test fun fitting() {
        assertEquals("80", fit(Kind.NUMBER, "80"))
        assertNull(fit(Kind.NUMBER, "80; rm x"))
        assertNull(fit(Kind.PACKAGE, "--force"))
        assertNull(fit(Kind.PACKAGE, "git;ls"))
        assertNull(fit(Kind.HOST, "-oProxyCommand=x"))
        assertEquals("me@home.example", fit(Kind.HOST, "me@home.example"))
        assertNull(fit(Kind.URL, "-o/x"))
        assertEquals("'https://a.b/?q=1&r=2'", fit(Kind.URL, "https://a.b/?q=1&r=2"))
        assertNull(fit(Kind.TEXT, ""))
    }

    @Test fun filling() {
        val text = "cp -i {file} {folder:Copy to}"
        assertEquals(listOf(Blank(Kind.FILE, "", 6..11), Blank(Kind.FOLDER, "Copy to", 13..28)), blanksOf(text))
        assertEquals("cp -i 'a {folder}' b", fill(text, listOf(fit(Kind.FILE, "a {folder}")!!, "b"))) // a value isn't filled again
        assertEquals("awk '{print \$1}'", fill("awk '{print \$1}'", emptyList()))
        assertTrue(blankInQuotes("echo \"{text}\""))
        assertTrue(blankInQuotes("echo '{text}'"))
        assertTrue(blankInQuotes("echo \"a \\\" {text}\""))
        assertFalse(blankInQuotes("echo \"a\" {text} 'b'"))
        assertFalse(blankInQuotes("echo \\\" {text}"))
    }

    @Test fun builtInList() {
        assertEquals(listOf("Files", "Packages", "Network", "Git", "SSH", "System"), builtIn.map { it.category }.distinct())
        assertTrue(builtIn.size > 70)
        assertEquals(builtIn.size, builtIn.map { it.text }.distinct().size)
        for (c in builtIn) {
            assertFalse(c.text, blankInQuotes(c.text))
            assertFalse(c.text, looksSecret(c.text))
            assertTrue("too long: ${c.what}", c.what.length <= 26)
            assertEquals("a blank that isn't one: ${c.text}", 0, Regex("\\{").findAll(c.text).count() - c.blanks.size)
        }
        assertEquals("wrongly marked", emptyList<String>(), builtIn.filter { looksRisky(it.text) != it.risky }.map { it.text })
        val lines = File("src/main/assets/commands.txt").readLines().count { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("[") }
        assertEquals("a line was skipped", lines, builtIn.size)
    }

    @Test fun risky() {
        for (s in listOf("rm x", "mv a b", "cp a b", "echo a > b", "git push -f", "git reset --hard", "sed s/a/b/ -i x", "find . -delete", "sudo rm -r x", "dd if=a of=b", "ls | tee x")) assertTrue(s, looksRisky(s))
        for (s in listOf("ls", "mv -i a b", "cp -ri a b", "echo a >> b", "ls 2>/dev/null", "ls > /dev/null", "ls 2>&1", "apt install git", "pkg install nano", "git stash", "tar czf a b", "tee -a x")) assertFalse(s, looksRisky(s))
    }

    @Test fun secrets() {
        for (s in listOf("mysql -u me -pabc", "curl -u me:pw https://x", "export TOKEN=abc", "PASSWORD='x' ./run", "git clone https://me:pw@host/x", "sshpass -p a ssh b",
            "curl -H 'Authorization: Bearer abc'", "x --password abc", "git clone https://ghp_abcdefghijklmnop@github.com/x", "x aB3dEfGhIjKlMnOpQrStUvWxYz0123456789", "API_KEY=1 x")) assertTrue(s, looksSecret(s))
        for (s in listOf("ls -la", "ssh me@host", "git clone ssh://git@host/x", "git show 0123456789abcdef0123456789abcdef01234567", "passwd", "ssh-keygen -t ed25519", "curl https://a.b/c")) assertFalse(s, looksSecret(s))
    }

    @Test fun ownList() {
        val own = listOf(Command("Backup", "tar czf b.tgz ~/notes", false, OWN), Command("Clean", "rm -r tmp = x", true, OWN))
        assertEquals(own, parseCommands(writeOwn(own), OWN))
        assertFalse(writeOwn(own).endsWith("\n"))
        assertEquals(emptyList<Command>(), parseCommands(writeOwn(emptyList()), OWN))
        assertEquals("a - b", cleanName("! a = b\n"))
        assertEquals(Trouble.SECRET, troubleWith("x --token abc"))
        assertEquals(Trouble.QUOTED_BLANK, troubleWith("echo '{text}'"))
        assertNull(troubleWith("ls"))
        assertEquals("ls -la", lastCommand("#1700000000\ncd\n#1700000001\nls -la\n\n"))
        assertNull(lastCommand(""))
    }

    @Test fun hosts() {
        val hosts = listOf(Host("home", "192.168.1.5", "me", 2222), Host("web", "example.org"), Host("six", "fe80::1", "a.b"))
        assertEquals(hosts, parseHosts(writeHosts(hosts)))
        assertEquals("me@192.168.1.5:2222", hosts[0].toString())
        assertEquals(emptyList<Host>(), parseHosts("Host *\n HostName x\nHost a b\nHostName c"))
        for (bad in listOf("a;b", "127.0.01", "1.2.3.256", "1.2.3.", "")) assertFalse(bad, goodAddress(bad))
        assertFalse(goodName("-x"))
        assertNull(goodPort("0"))
        assertNull(goodPort("70000"))
        assertEquals("Include $HOSTS_FILE\n\nHost x", withInclude("Host x"))
        assertNull(withInclude("Include $HOSTS_FILE\n"))
    }
}
