package io.github.djmcc34.porthole

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.webkit.CookieManager
import java.io.File

/**
 * Throws away what WebView saved, except the cookies of the sites to stay signed in to.
 * CookieManager can't list cookies, so this reads WebView's own cookie file, which is in our folder.
 */
object Clean {
    private fun webFolder(context: Context) = File(context.dataDir, "app_webview")

    private fun cookieFile(context: Context) =
        listOf("Default/Cookies", "Cookies").map { File(webFolder(context), it) }.firstOrNull { it.isFile }

    /** Deletes everything under [folder] but the files in [keep]. */
    fun prune(folder: File, keep: Set<File>) {
        folder.listFiles()?.forEach { child ->
            when {
                child in keep -> {}
                keep.any { it.startsWith(child) } -> prune(child, keep)
                else -> child.deleteRecursively()
            }
        }
    }

    /** Cache, site storage, history: all of it. The cookie file stays only if there are sites to keep. */
    fun files(context: Context, sites: Set<String>) {
        val cookies = cookieFile(context)?.takeIf { sites.isNotEmpty() }
        prune(webFolder(context), listOfNotNull(cookies, cookies?.let { File(it.path + "-journal") }).toSet())
        prune(context.cacheDir, emptySet())
    }

    private fun open(file: File, flags: Int) = SQLiteDatabase.openDatabase(
        file,
        SQLiteDatabase.OpenParams.Builder()
            .setOpenFlags(flags or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
            .setJournalMode("DELETE") // as WebView has it
            .build(),
    )

    /** Only for a fresh start, before any WebView exists. */
    fun atStart(context: Context, sites: Set<String>) {
        files(context, sites)
        val file = cookieFile(context) ?: return
        try {
            open(file, SQLiteDatabase.OPEN_READWRITE).use { db ->
                val gone = ArrayList<String>()
                db.rawQuery("SELECT DISTINCT host_key FROM cookies", null).use {
                    while (it.moveToNext()) if (!Address.keeps(it.getString(0), sites)) gone.add(it.getString(0))
                }
                gone.forEach { db.delete("cookies", "host_key = ?", arrayOf(it)) }
            }
        } catch (e: Exception) {
            file.delete() // a file we can't read is not one to keep
        }
    }

    /** While WebView is running: ask it to expire every cookie that isn't from a kept site. */
    fun cookies(context: Context, sites: Set<String>, done: () -> Unit) {
        val manager = CookieManager.getInstance()
        if (sites.isEmpty()) {
            manager.removeAllCookies { done() }
            return
        }
        manager.flush()
        val copy = File(context.cacheDir, "cookies-copy")
        try {
            cookieFile(context)?.copyTo(copy, overwrite = true)
            open(copy, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT host_key, name, path FROM cookies", null).use {
                    while (it.moveToNext()) {
                        val host = it.getString(0)
                        if (Address.keeps(host, sites)) continue
                        val path = it.getString(2)
                        val domain = if (host.startsWith(".")) "; Domain=$host" else ""
                        manager.setCookie(
                            "https://${host.removePrefix(".")}$path",
                            "${it.getString(1)}=; Path=$path; Max-Age=0; Secure$domain",
                        )
                    }
                }
            }
            manager.flush()
            done()
        } catch (e: Exception) {
            manager.removeAllCookies { done() } // if in doubt, sign out of everything
        } finally {
            copy.delete()
        }
    }
}
