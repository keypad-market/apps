package io.github.djmcc34.ziptie

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import java.io.File
import java.io.IOException

/**
 * Lists and unpacks every archive in Download/ziptie-test on the phone with the app's own code, and writes what happened to
 * results.txt there. The storage permission has to be given first. How to run it: ../docs/notes.md.
 */
class PhoneTest : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        super.onStart()
        val folder = File(Environment.getExternalStorageDirectory(), "Download/ziptie-test")
        val out = File(folder, "out")
        val unpacker = Unpacker(targetContext)
        val lines = folder.listFiles()!!.filter { it.isFile && it.name != "results.txt" }.sorted().map { file ->
            out.deleteRecursively()
            val start = SystemClock.elapsedRealtime()
            var listed = 0L
            val what = try {
                val archive = openArchive(file, unpacker::open)
                val contents = list(archive)
                listed = SystemClock.elapsedRealtime() - start
                val report = extract(archive, contents.items, out, emptySet(), Existing.KEEP_BOTH, 1L shl 30)
                val written = out.walk().filter { it.isFile }.toList()
                check(written.size == report.done) { "${written.size} files, not ${report.done}" }
                val more = report.trouble?.let { "then ${it.why}: ${it.message}" } ?: report.failed.groupBy { it.second }.map { "${it.value.size} ${it.key}" }.joinToString()
                (if (more.isEmpty()) "OK  " else "PART") + " files=${report.done} bytes=${written.sumOf { it.length() }} links=${contents.links} unsafe=${contents.unsafe} locked=${contents.locked} $more"
            } catch (e: Trouble) {
                "NO   ${e.why}: ${e.message}"
            } catch (e: IOException) {
                "NO   $e"
            } catch (e: Exception) {
                "BUG  $e"
            }
            "${file.name} | $what | list ${listed} ms, all ${SystemClock.elapsedRealtime() - start} ms"
        }
        out.deleteRecursively()
        File(folder, "results.txt").writeText(lines.joinToString("\n"))
        finish(Activity.RESULT_OK, Bundle().apply { putString("done", "${lines.size} archives") })
    }
}
