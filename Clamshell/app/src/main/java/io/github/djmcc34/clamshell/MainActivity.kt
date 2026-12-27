package io.github.djmcc34.clamshell

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.util.AtomicFile
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.confirm
import io.github.djmcc34.shared.tell
import java.io.File
import java.io.IOException

private const val RECENT = 18
private val NEEDS_LINUX = setOf("Packages", "Git", "SSH")

class MainActivity : Activity(), TermView.Keys, Shell.Watcher {
    private val linux by lazy { Linux(this) }
    private val prefs by lazy { getSharedPreferences("state", MODE_PRIVATE) }
    private val builtIn by lazy { parseCommands(assets.open("commands.txt").bufferedReader().use { it.readText() }) }
    private val ownFile by lazy { AtomicFile(File(filesDir, "own-commands.txt")) }
    private val hostsFile by lazy { AtomicFile(File(linux.home, ".ssh/$HOSTS_FILE")) }
    private var own = emptyList<Command>()
    private var hosts = emptyList<Host>()

    private lateinit var frame: FrameLayout
    private lateinit var term: TermView
    private val screens = ArrayList<View>() // on top of the terminal

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        own = read(ownFile)?.let { parseCommands(it, OWN) } ?: emptyList()
        hosts = read(hostsFile)?.let(::parseHosts) ?: emptyList()
        term = TermView(this, this).apply { letters = prefs.getInt("letters", 10) }
        frame = FrameLayout(this).apply { addView(term) }
        setContentView(frame)

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE

        Shell.watcher = this
        when {
            Shell.session != null -> term.session = Shell.session
            !linux.installed && !prefs.getBoolean("later", false) -> offerSetup()
            else -> begin()
        }
        term.requestFocus()
        screens.lastOrNull()?.requestFocus()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (Shell.watcher === this) Shell.watcher = null
        install?.halt()
    }

    private fun read(file: AtomicFile) = try { file.openRead().bufferedReader().use { it.readText() } } catch (_: IOException) { null }

    private fun write(file: AtomicFile, text: String) {
        try {
            file.baseFile.parentFile?.mkdirs()
            val out = file.startWrite()
            try {
                out.write(text.toByteArray())
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        } catch (e: IOException) {
            tell(this, getString(R.string.not_saved, e.message ?: ""))
        }
    }

    // === SECTION: The session ===

    private fun begin() {
        term.session = Shell.start(this, linux)
    }

    override fun changed() = term.changed()
    override fun ended() = term.changed()
    override fun again() = begin()
    override fun close() = finish()

    override fun leave() {
        moveTaskToBack(true)
        Toast.makeText(this, if (Shell.running) R.string.goes_on else R.string.no_session, Toast.LENGTH_SHORT).show()
    }

    private fun end() = confirm(this, getString(R.string.end_question)) { Shell.session?.finishIfRunning() }

    // === SECTION: Screens ===

    private fun show(view: View) {
        screens += view
        frame.addView(view)
        view.requestFocus()
    }

    private fun pop() {
        frame.removeView(screens.removeLastOrNull() ?: return)
        (screens.lastOrNull() as? PickView)?.reload()
        (screens.lastOrNull() ?: term).requestFocus()
    }

    private fun home() {
        while (screens.isNotEmpty()) pop()
    }

    private fun write(title: String, note: String = "", initial: String = "", check: (String) -> String? = { null }, done: (String) -> Unit) =
        show(LineView(this, title, note, initial, check, { pop(); done(it) }, ::pop))

    private fun pick(title: String, okHint: Int, menu: (Item?) -> Unit = { menu() }, start: Int = 0, items: () -> List<Item>) =
        show(PickView(this, title, getString(okHint), items, menu, ::pop, start))

    override fun menu() = choose(this, null, buildList {
        fun add(name: Int, action: () -> Unit) = add(getString(name) to action)
        if (screens.isEmpty()) {
            add(R.string.menu_commands, ::commands)
            add(R.string.menu_hosts, ::hostList)
            add(R.string.menu_save_last, ::saveLast)
            add(R.string.menu_paste, ::paste)
            add(R.string.menu_copy, ::copy)
        }
        add(R.string.menu_size, ::size)
        if (!linux.complete && screens.none { it is SetupView }) add(R.string.setup, ::offerSetup)
        if (screens.lastOrNull() is SetupView) add(R.string.not_now, ::stopSetup)
        if (!allowed) add(R.string.menu_files, ::askFiles)
        if (Shell.running && screens.isEmpty()) {
            add(R.string.menu_leave, ::leave)
            add(R.string.menu_end, ::end)
        }
        add(R.string.licenses, ::licenses)
        add(R.string.help) { tell(this@MainActivity, getString(R.string.help_text), getString(R.string.help)) }
    })

    private fun licenses() = choose(this, getString(R.string.licenses), listOf(
        R.string.about to "licenses.txt", R.string.gpl3 to "gpl-3.0.txt", R.string.gpl2 to "gpl-2.0.txt", R.string.lgpl3 to "lgpl-3.0.txt", R.string.apache2 to "apache-2.0.txt",
    ).map { (name, file) -> getString(name) to { tell(this, assets.open(file).bufferedReader().use { it.readText() }, getString(name)) } })

    private fun size() {
        fun columns(size: Int) = (term.width / Paint().apply { typeface = Typeface.MONOSPACE; textSize = size.toFloat() }.measureText("X")).toInt()
        // Letters are whole pixels wide, so some sizes differ only in height; of those the biggest is the easiest to read.
        choose(this, getString(R.string.menu_size), (18 downTo 8).distinctBy(::columns).reversed().map { size ->
            getString(if (size == term.letters) R.string.size_now else R.string.size, size, columns(size)) to {
                term.letters = size
                prefs.edit().putInt("letters", size).apply()
            }
        })
    }

    // === SECTION: Clipboard and files ===

    private val clipboard get() = getSystemService(ClipboardManager::class.java)

    private fun paste() {
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trimEnd('\n', '\r') ?: ""
        val put = { Shell.session?.emulator?.paste(text); Unit }
        when {
            text.isEmpty() -> tell(this, getString(R.string.nothing_to_paste))
            text.any { it == '\n' || it == '\r' } -> confirm(this, getString(R.string.paste_lines, text.lines().size), put)
            else -> put()
        }
    }

    private fun copy() {
        clipboard.setPrimaryClip(ClipData.newPlainText(null, term.visibleText()))
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }

    private val allowed get() = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    private fun askFiles() = requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 0)

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) = when {
        allowed -> tell(this, getString(R.string.files_allowed))
        results.isNotEmpty() && !shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE) -> tell(this, getString(R.string.allow_in_settings))
        else -> Unit
    }

    // === SECTION: Setting up ===

    private var install: Linux.Install? = null

    private fun offerSetup() {
        show(SetupView(this, ::setUp, ::stopSetup, ::menu))
        if (linux.installed) setUp() // only ssh and git are missing: nothing to ask
    }

    private fun setUp() {
        val view = screens.lastOrNull() as? SetupView ?: return
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val fresh = !linux.installed
        install = linux.Install { now ->
            view.install = now
            if (now.problem != null) quiet()
            if (now.step == Linux.Step.DONE) {
                quiet()
                install = null
                screens.remove(view)
                frame.removeView(view)
                if (fresh) {
                    // The Android shell from before makes room for the new one.
                    Shell.session?.finishIfRunning()
                    begin()
                }
                term.requestFocus()
                tell(this, getString(if (now.withoutPackages) R.string.ready_without else R.string.ready))
            }
        }.also {
            view.install = it
            it.start()
        }
    }

    private fun quiet() = window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    private fun stopSetup() {
        val busy = install?.takeIf { it.problem == null }
        if (busy == null) return leaveSetup()
        confirm(this, getString(R.string.stop_setup)) {
            busy.halt()
            leaveSetup()
        }
    }

    private fun leaveSetup() {
        install = null
        quiet()
        prefs.edit().putBoolean("later", true).apply()
        pop()
        if (Shell.session == null) begin()
    }

    // === SECTION: Commands ===

    private fun list(name: String) = (prefs.getString(name, "") ?: "").split('\n').filter { it.isNotEmpty() }
    private fun keep(name: String, list: List<String>) = prefs.edit().putInt("version", 1).putString(name, list.joinToString("\n")).apply()

    /** Favorites and what was used are remembered by the command's text, with its blanks still empty. */
    private fun known(texts: List<String>) = (own + builtIn).associateBy { it.text }.let { all -> texts.mapNotNull(all::get) }

    override fun commands() {
        val names = builtIn.map { it.category }.distinct()
        pick(getString(R.string.commands), R.string.ok_open, { commandMenu(null) }) {
            listOf(
                Item(getString(R.string.favorites), getString(R.string.favorites_note)) { category(getString(R.string.favorites)) { known(list("favorites")) } },
                Item(getString(R.string.recent), getString(R.string.recent_note)) { category(getString(R.string.recent)) { known(list("recent")) } },
            ) + names.map { name -> Item(name, notes[name] ?: "") { category(name) { builtIn.filter { it.category == name } } } } +
                Item(getString(R.string.own), getString(R.string.own_note)) { category(getString(R.string.own)) { own } }
        }
    }

    private val notes by lazy { resources.getStringArray(R.array.category_notes).associate { it.substringBefore('=') to it.substringAfter('=') } }

    private fun category(title: String, commands: () -> List<Command>) = pick(title, R.string.ok_line, { commandMenu(it?.key as? Command) }) {
        val favorites = list("favorites")
        commands().map { c -> Item(c.what, c.text, (if (c.risky) "⚠" else "") + if (c.text in favorites) "★" else "", c) { use(c) } }
            .ifEmpty { listOf(Item(getString(R.string.nothing_here), getString(R.string.nothing_here_note)) { commandMenu(null) }) }
    }

    private fun commandMenu(c: Command?) = choose(this, c?.what, buildList {
        fun add(name: Int, action: () -> Unit) = add(getString(name) to action)
        if (c != null) {
            val favorites = list("favorites")
            if (c.text in favorites) add(R.string.not_favorite) { keep("favorites", favorites - c.text); reload() }
            else add(R.string.favorite) { keep("favorites", favorites + c.text); reload() }
        }
        add(R.string.new_command) { newCommand("", "") }
        if (lastCommand() != null) add(R.string.menu_save_last, ::saveLast)
        if (c != null && c in own) {
            add(R.string.edit) { newCommand(c.what, c.text, c) }
            add(R.string.delete) { confirm(this@MainActivity, getString(R.string.delete_question, c.what)) {
                keepOwn(own - c)
                keep("favorites", list("favorites") - c.text)
                keep("recent", list("recent") - c.text)
            } }
        } else if (c != null) add(R.string.copy_to_own) { newCommand(c.what, c.text) }
        add(R.string.help) { tell(this@MainActivity, getString(R.string.commands_help), getString(R.string.help)) }
    })

    private fun reload() = (screens.lastOrNull() as? PickView)?.reload()

    private fun keepOwn(new: List<Command>) {
        own = new
        write(ownFile, writeOwn(new))
        reload()
    }

    private fun trouble(text: String) = when (troubleWith(text)) {
        Trouble.EMPTY -> getString(R.string.empty)
        Trouble.SECRET -> getString(R.string.secret)
        Trouble.QUOTED_BLANK -> getString(R.string.quoted_blank)
        null -> null
    }

    private fun newCommand(what: String, text: String, old: Command? = null) {
        write(getString(R.string.the_command), getString(R.string.blanks_note), text, ::trouble) { command ->
            write(getString(R.string.what_does_it), command, what, { if (cleanName(it).isEmpty()) getString(R.string.empty) else null }) { name ->
                val new = Command(cleanName(name), command, looksRisky(command), OWN)
                keepOwn(if (old == null) own.filter { it.text != command } + new else own.map { if (it == old) new else it })
                if (old != null && old.text != command) for (l in listOf("favorites", "recent")) keep(l, list(l).map { if (it == old.text) command else it })
                Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun lastCommand() = try { lastCommand(File(linux.home, ".bash_history").readText()) } catch (_: IOException) { null }

    private fun saveLast() {
        val last = lastCommand() ?: return tell(this, getString(R.string.no_last))
        trouble(last)?.let { return tell(this, it) }
        newCommand("", last)
    }

    /** Asks for the blanks one by one, then puts the command on the line. It never presses Enter. */
    private fun use(c: Command) {
        if (!linux.installed && c.category in NEEDS_LINUX) return tell(this, getString(R.string.needs_linux))
        next(c, c.blanks, emptyList())
    }

    private fun next(c: Command, blanks: List<Blank>, values: List<String>) {
        val blank = blanks.getOrNull(values.size) ?: return finish(c, fill(c.text, values))
        val depth = screens.size
        ask(blank) { value ->
            while (screens.size > depth) pop()
            next(c, blanks, values + value)
        }
    }

    private fun finish(c: Command, line: String) {
        val put = {
            keep("recent", (listOf(c.text) + (list("recent") - c.text)).take(RECENT))
            home()
            if (!Shell.running) begin()
            term.put(line)
        }
        if (c.risky) confirm(this, getString(R.string.risky_question, line), put) else put()
    }

    private fun ask(blank: Blank, done: (String) -> Unit) {
        val title = blank.label.ifEmpty { getString(when (blank.kind) {
            Kind.FILE -> R.string.which_file
            Kind.FOLDER -> R.string.which_folder
            Kind.HOST -> R.string.which_host
            Kind.PACKAGE -> R.string.which_package
            Kind.NUMBER -> R.string.which_number
            else -> R.string.which_text
        }) }
        val typed = {
            write(title, "", "", { if (fit(blank.kind, it) != null) null else getString(if (it.isEmpty()) R.string.empty else R.string.not_fitting) }) { done(fit(blank.kind, it)!!) }
        }
        when (blank.kind) {
            Kind.FILE, Kind.FOLDER -> {
                val start = Shell.session?.pid?.takeIf { it > 0 }?.let(linux::folderOf) ?: linux.home
                browse(title, start, start, blank.kind == Kind.FOLDER, typed, done)
            }
            Kind.HOST -> pick(title, R.string.ok_take) {
                hosts.map { h -> Item(h.name, h.toString()) { done(if (blank.label.isEmpty()) h.name else h.address) } } +
                    Item(getString(R.string.type_it), getString(R.string.type_host_note), open = typed) + Item(getString(R.string.new_host)) { newHost(null) }
            }
            else -> typed()
        }
    }

    private fun browse(title: String, start: File, folder: File, wantFolder: Boolean, typed: () -> Unit, done: (String) -> Unit) {
        fun name(f: File): String {
            val inside = start.path.trimEnd('/') + "/"
            return quotePath(if (f == start) "." else if (f.path.startsWith(inside)) f.path.substring(inside.length) else linux.inShell(f))
        }
        val files = folder.listFiles()
        val sorted = files?.filter { it.isDirectory || !wantFolder }?.sortedWith(compareBy({ it.name.startsWith(".") }, { !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
        val up = folder.parentFile?.takeIf { folder != linux.files }
        val before = (if (wantFolder) 2 else 1) + (if (up != null) 1 else 0)
        pick(title, R.string.ok_take, start = if (sorted.isEmpty()) 0 else before) {
            buildList {
                val here = linux.inShell(folder)
                if (wantFolder) add(Item(getString(R.string.this_folder), here) { done(name(folder)) })
                add(Item(getString(R.string.type_it), here, open = typed))
                if (up != null) add(Item("..", getString(R.string.up_note)) { swap { browse(title, start, up, wantFolder, typed, done) } })
                if (files == null) add(Item(getString(R.string.cant_look), getString(R.string.cant_look_note)) {})
                for (f in sorted) add(if (f.isDirectory) Item(f.name + "/", here) { swap { browse(title, start, f, wantFolder, typed, done) } } else Item(f.name, here) { done(name(f)) })
            }
        }
    }

    /** Shows the next folder in place of this one. */
    private fun swap(show: () -> Unit) {
        frame.removeView(screens.removeAt(screens.lastIndex))
        show()
    }

    // === SECTION: SSH hosts ===

    private fun hostList() {
        pick(getString(R.string.menu_hosts), R.string.ok_line, { hostMenu(it?.key as? Host) }) {
            hosts.map { h -> Item(h.name, h.toString(), key = h) {
                use(Command("", "ssh ${h.name}", false, "SSH"))
            } } + Item(getString(R.string.new_host), getString(R.string.new_host_note)) { newHost(null) }
        }
    }

    private fun hostMenu(h: Host?) = choose(this, h?.name, buildList {
        fun add(name: Int, action: () -> Unit) = add(getString(name) to action)
        add(R.string.new_host) { newHost(null) }
        if (h != null) {
            add(R.string.edit) { newHost(h) }
            add(R.string.delete) { confirm(this@MainActivity, getString(R.string.delete_question, h.name)) { keepHosts(hosts - h) } }
        }
        add(R.string.help) { tell(this@MainActivity, getString(R.string.hosts_help), getString(R.string.help)) }
    })

    private fun keepHosts(new: List<Host>) {
        hosts = new
        write(hostsFile, writeHosts(new))
        val ssh = File(linux.home, ".ssh")
        val config = File(ssh, "config")
        try {
            withInclude(if (config.exists()) config.readText() else "")?.let { write(AtomicFile(config), it) }
            // ssh refuses files that others could write
            for (f in listOf(ssh, config, hostsFile.baseFile)) android.system.Os.chmod(f.path, if (f == ssh) 448 else 384) // 0700, 0600
        } catch (e: Exception) {
            tell(this, getString(R.string.not_saved, e.message ?: ""))
        }
        reload()
    }

    private fun newHost(old: Host?) {
        fun check(good: (String) -> Boolean) = { s: String -> if (good(s)) null else getString(if (s.isEmpty()) R.string.empty else R.string.not_fitting) }
        write(getString(R.string.host_address), getString(R.string.host_address_note), old?.address ?: "", check(::goodAddress)) { address ->
            write(getString(R.string.host_user), getString(R.string.host_user_note), old?.user ?: "", check { it.isEmpty() || goodName(it) }) { user ->
                write(getString(R.string.host_port), getString(R.string.host_port_note), "${old?.port ?: 22}", check { goodPort(it) != null }) { port ->
                    write(getString(R.string.host_name), getString(R.string.host_name_note), old?.name ?: address.substringBefore('.').takeIf { goodName(it) && it.any(Char::isLetter) }.orEmpty(),
                        { s -> if (!goodName(s)) getString(R.string.not_fitting) else if (hosts.any { it.name == s && it != old }) getString(R.string.name_taken) else null }) { name ->
                        val new = Host(name, address, user, port.toInt())
                        keepHosts(if (old == null) hosts + new else hosts.map { if (it == old) new else it })
                    }
                }
            }
        }
    }
}
