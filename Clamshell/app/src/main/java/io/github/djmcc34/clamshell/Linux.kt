package io.github.djmcc34.clamshell

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.system.Os
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Termux's first packages: one exact archive, known by its sum. Newer packages come from Termux's server through apt. */
private const val ARCHIVE = "https://github.com/termux/termux-packages/releases/download/bootstrap-2026.12.20-r1%2Bapt.android-7/bootstrap-arm.zip"
private const val ARCHIVE_SUM = "e6e6072aa6f823a752292ba039e4814c96be414ceb9b7ea63d93c42aa3a53615"
const val ARCHIVE_MB = 31
const val NEEDED_SPACE = 450_000_000L // with room for the first own packages
private const val FIRST_PACKAGES = "openssh git"

/**
 * Termux's programs in our own folder. They expect to live in Termux's; proot, which starts them, shows them ours under that name.
 * Android forbids starting a program an app has downloaded, but proot loads them itself with a loader that is part of the app.
 */
class Linux(private val context: Context) {
    val files: File = context.filesDir.canonicalFile
    private val usr = File(files, "usr")
    private val libs: String = context.applicationInfo.nativeLibraryDir
    val home = File(files, "home").apply { mkdirs() }
    val installed get() = usr.isDirectory
    /** With ssh and git too: the first packages can fail on their own, then setting up is offered again for them. */
    val complete get() = installed && File(usr, "bin/git").exists() && File(usr, "bin/ssh").exists()

    /** A program and its arguments, to run in Termux's surroundings. [usr] is another place than usual while installing. */
    fun command(vararg program: String, at: File = usr) = arrayOf(
        "$libs/libproot.so", "--kill-on-exit", "-b", "$files:$THEIR_FILES", "-b", "$at:$THEIR_FILES/usr", "-b", "${context.cacheDir.canonicalPath}:/data/data/com.termux/cache",
        "-w", "$THEIR_FILES/home", *program,
    )

    fun environment(): Map<String, String> = kept() + mapOf(
        "PROOT_LOADER" to "$libs/libloader.so",
        "PROOT_TMP_DIR" to File(context.cacheDir, "proot").apply { mkdirs() }.path,
        "HOME" to "$THEIR_FILES/home",
        "PREFIX" to "$THEIR_FILES/usr",
        "TMPDIR" to "$THEIR_FILES/usr/tmp",
        "PATH" to "$THEIR_FILES/usr/bin:/system/bin",
        "TERMUX_APP_PACKAGE_MANAGER" to "apt",
        "TERMUX_MAIN_PACKAGE_FORMAT" to "debian",
        "TERMUX_HUSHLOGIN" to "1", // its welcome sends people with problems to Termux
        // With every prompt: the last command can be saved, and the lists of files start where the shell is. proot doesn't tell where that is.
        "PROMPT_COMMAND" to "history -a; printf %s \"\$PWD\" > $THEIR_FILES/folder",
        "HISTIGNORE" to HISTORY_LEAVES_OUT,
    )

    /** Android's own shell, for when the Linux tools aren't there. */
    fun androidEnvironment(): Map<String, String> = kept() + mapOf("HOME" to home.path, "TMPDIR" to context.cacheDir.path, "PATH" to (System.getenv("PATH") ?: "/system/bin"),
        // Android's prompt with the whole path would fill the line. This shell reads the file that ENV names when it starts.
        "ENV" to File(context.cacheDir, "prompt").apply { writeText("PS1='\${PWD##*/} $ '\n") }.path)

    private fun kept() = System.getenv().filterKeys { it.startsWith("ANDROID_") || it.endsWith("CLASSPATH") || it == "EXTERNAL_STORAGE" } +
        mapOf("TERM" to "xterm-256color", "COLORTERM" to "truecolor", "LANG" to "en_US.UTF-8")

    private val noted = File(files, "folder")

    fun forgetFolder() = noted.delete()

    /** The folder the shell with [pid] is in, as a file of ours. */
    fun folderOf(pid: Int): File {
        val path = try { if (installed) fromShell(noted.readText(), files.path) else Os.readlink("/proc/$pid/cwd") } catch (_: Exception) { return home }
        return File(path).takeIf { it.isDirectory } ?: home
    }

    /** How the shell calls [file]. */
    fun inShell(file: File) = if (installed) toShell(file.path, files.path) else file.path

    // === SECTION: Installing ===

    enum class Step { DOWNLOAD, UNPACK, PREPARE, PACKAGES, DONE }
    enum class Problem { CONNECTION, DAMAGED, SPACE, OTHER }

    /** One try to install. [changed] is called on the main thread. */
    inner class Install(private val changed: (Install) -> Unit) : Thread("install") {
        @Volatile var step = Step.DOWNLOAD; private set
        @Volatile var part = 0f; private set
        @Volatile var problem: Problem? = null; private set
        @Volatile var detail = ""; private set
        @Volatile var withoutPackages = false; private set
        @Volatile var stopped = false; private set
        @Volatile private var process: Process? = null
        private val main = Handler(Looper.getMainLooper())
        private var told = 0L

        fun halt() {
            stopped = true
            process?.destroy()
        }

        private fun tell(now: Boolean = false) {
            val time = System.currentTimeMillis()
            if (!now && time - told < 200) return
            told = time
            main.post { if (!stopped) changed(this) }
        }

        private fun go(next: Step) {
            if (stopped) throw Stopped()
            step = next
            part = 0f
            detail = ""
            tell(true)
        }

        override fun run() {
            try {
                if (!installed) {
                    if (files.usableSpace < NEEDED_SPACE) return fail(Problem.SPACE, "")
                    go(Step.DOWNLOAD)
                    val archive = File(context.cacheDir, "first-packages.zip")
                    download(ARCHIVE, ARCHIVE_SUM, archive, { stopped }) { done, total ->
                        part = done.toFloat() / total.coerceAtLeast(1)
                        tell()
                    }
                    go(Step.UNPACK)
                    val new = File(files, "usr-new")
                    new.deleteRecursively()
                    archive.inputStream().use { input -> unpack(input, new, Os::symlink) {
                        if (stopped) throw Stopped()
                        part = it / 4000f // about as many files as there are
                        tell()
                    } }
                    go(Step.PREPARE)
                    val ready = "$THEIR_FILES/usr/etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh"
                    if (execute(new, "$THEIR_FILES/usr/bin/bash", ready) != 0) return fail(Problem.OTHER, detail)
                    if (stopped) throw Stopped()
                    if (!new.renameTo(usr)) throw IOException("Can't rename the folder")
                    archive.delete()
                }
                go(Step.PACKAGES)
                withoutPackages = execute(usr, "$THEIR_FILES/usr/bin/sh", "-c", "apt-get update && apt-get install -y $FIRST_PACKAGES") != 0
                go(Step.DONE)
            } catch (_: Stopped) {
            } catch (_: Damaged) {
                fail(Problem.DAMAGED, "")
            } catch (e: IOException) {
                fail(if (step == Step.DOWNLOAD) Problem.CONNECTION else if (files.usableSpace < 20_000_000) Problem.SPACE else Problem.OTHER, e.message ?: "")
            }
        }

        private fun fail(what: Problem, why: String) {
            problem = what
            detail = why
            tell(true)
        }

        private fun execute(at: File, vararg program: String): Int {
            val builder = ProcessBuilder(*command(*program, at = at)).redirectErrorStream(true).directory(home)
            builder.environment().clear()
            builder.environment().putAll(environment() + ("DEBIAN_FRONTEND" to "noninteractive"))
            val running = builder.start().also { process = it }
            running.outputStream.close()
            running.inputStream.bufferedReader().forEachLine { line -> line.trim().ifEmpty { null }?.let { detail = it; tell() } }
            running.waitFor(5, TimeUnit.MINUTES)
            process = null
            return running.exitValue()
        }
    }
}
