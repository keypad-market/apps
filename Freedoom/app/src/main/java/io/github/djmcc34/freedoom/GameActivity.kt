package io.github.djmcc34.freedoom

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/** Runs in its own process, which ends when the player quits from the game's menu. */
class GameActivity : Activity(), SurfaceHolder.Callback {
    private val prefs by lazy { getSharedPreferences("freedoom", Context.MODE_PRIVATE) }
    private lateinit var screen: SurfaceView
    private lateinit var status: StatusView
    private lateinit var notice: TextView
    private var sideways = false
    private var paused = true
    private var front = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        screen = SurfaceView(this)
        screen.holder.addCallback(this)
        status = StatusView(this)
        notice = TextView(this).apply {
            setBackgroundColor(Color.BLACK)
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(12, 12, 12, 12)
            setText(R.string.preparing)
        }
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        root.addView(screen)
        root.addView(status)
        root.addView(notice, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        root.isFocusableInTouchMode = true
        root.defaultFocusHighlightEnabled = false
        setContentView(root)
        root.requestFocus()
        hideSoftKeyBar(this)
        sideways = prefs.getBoolean("sideways", false)
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (screen.tag != sideways) arrange() }
        if (!started) prepare(intent.getIntExtra("phase", 1)) else ready()
    }

    /** Upright: a 4:3 picture on top and a big status bar below. Sideways: the picture fills the screen. */
    private fun arrange() {
        val root = screen.parent as FrameLayout
        if (root.width == 0) return
        screen.tag = sideways
        val picture = if (sideways) root.height else root.width * 3 / 4
        root.post {
            screen.layoutParams = FrameLayout.LayoutParams(-1, picture, Gravity.TOP)
            status.layoutParams = FrameLayout.LayoutParams(-1, root.height - picture, Gravity.BOTTOM)
            status.visibility = if (sideways) View.GONE else View.VISIBLE
        }
        Engine.layout(sideways, prefs.getBoolean("run", true))
    }

    private fun prepare(phase: Int) {
        thread {
            val wad = File(filesDir, "freedoom$phase.wad")
            try {
                if (!wad.exists()) {
                    // Renamed only once complete, so a half-copied file is never used.
                    val part = File(filesDir, "part")
                    assets.open(wad.name).use { from -> part.outputStream().use { from.copyTo(it) } }
                    if (!part.renameTo(wad)) throw IOException("rename failed")
                }
            } catch (_: IOException) {
                File(filesDir, "part").delete() // don't leave half a copy filling the phone
                runOnUiThread { notice.setText(R.string.no_space) }
                return@thread
            }
            val saves = File(filesDir, "phase$phase").apply { mkdirs() }
            runOnUiThread {
                if (isDestroyed || started) return@runOnUiThread
                started = true
                Engine.start(saves.path, arrayOf("-iwad", wad.path) + testArgs())
                ready()
                paused = false
                notice.visibility = View.GONE
                status.resume()
                if (!front) pause()  // left while it was loading
            }
        }
    }

    /** Debug builds can be told to jump straight to a level. */
    private fun testArgs(): Array<String> {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return emptyArray()
        return intent.getStringExtra("args")?.split(" ")?.toTypedArray() ?: emptyArray()
    }

    private fun ready() {
        notice.setText(R.string.paused)
        arrange()
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Engine.surface(holder.surface)
    override fun surfaceDestroyed(holder: SurfaceHolder) = Engine.surface(null)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) pause()
    }

    override fun onResume() {
        super.onResume()
        front = true
    }

    override fun onPause() {
        front = false
        pause()
        super.onPause()
    }

    private fun pause() {
        if (paused || !started) return
        paused = true
        Engine.pause(true)
        Music.away(true)
        status.pause()
        notice.visibility = View.VISIBLE
    }

    private fun resumeGame() {
        paused = false
        notice.visibility = View.GONE
        Engine.pause(false)
        Music.away(false)
        status.resume()
    }

    // Back is a real key here, and the game needs its presses like any other's.
    @SuppressLint("GestureBackNavigation")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val ours = code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
            code == KeyEvent.KEYCODE_SOFT_LEFT || code == KeyEvent.KEYCODE_SOFT_RIGHT ||
            code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_BACK
        if (!ours || !started) return super.dispatchKeyEvent(event)
        if (event.repeatCount > 0) return true
        val down = event.action == KeyEvent.ACTION_DOWN
        when {
            paused -> when {
                // Leaving from the pause notice is safe: pausing has saved the level.
                code == KeyEvent.KEYCODE_BACK -> if (!down) finish()
                down -> resumeGame()
            }
            code == KeyEvent.KEYCODE_7 && !status.mapOpen() -> if (down) {
                sideways = !sideways
                prefs.edit().putBoolean("sideways", sideways).apply()
                arrange()
            }
            else -> Engine.key(code, down)
        }
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        // The engine can't start twice in one process, so a finished game takes its process along.
        if (isFinishing) android.os.Process.killProcess(android.os.Process.myPid())
    }

    private companion object {
        /** Outlives the activity, like the engine itself. */
        var started = false
    }
}
