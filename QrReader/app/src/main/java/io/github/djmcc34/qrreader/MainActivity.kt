package io.github.djmcc34.qrreader

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout

class MainActivity : Activity(), ScreenView.Host, SurfaceHolder.Callback {
    private lateinit var preview: SurfaceView
    private lateinit var screen: ScreenView
    private lateinit var scanner: Scanner
    private var resumed = false
    private var ready = false // the preview surface has the camera's frame size
    private var failed = false
    private var asked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preview = SurfaceView(this)
        screen = ScreenView(this, this)
        scanner = Scanner(this, onText = { if (screen.text == null) screen.show(it) }, onError = {
            failed = true
            changed()
        })
        preview.holder.addCallback(this)
        preview.holder.setFixedSize(FRAME_WIDTH, FRAME_HEIGHT)
        setContentView(FrameLayout(this).apply {
            addView(preview)
            addView(screen)
        })

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE

        val debug = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        // Test builds can be handed a made-up code: am start ... --es text "..."
        val start = savedInstanceState?.getString("text") ?: if (debug) intent.getStringExtra("text") else null
        if (start != null) screen.show(start)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("text", screen.text)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        failed = false
        if (!allowed() && !asked) ask()
        changed()
    }

    override fun onPause() {
        resumed = false
        scanner.stop()
        super.onPause()
    }

    override fun onDestroy() {
        scanner.release()
        super.onDestroy()
    }

    private fun allowed() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun ask() {
        asked = true
        requestPermissions(arrayOf(Manifest.permission.CAMERA), 0)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) =
        changed()

    /** Starts or stops the camera to match what is on screen. */
    override fun changed() {
        screen.problem = when {
            !allowed() -> "Camera not allowed"
            failed -> "Camera unavailable"
            else -> null
        }
        val scan = screen.text == null && screen.problem == null
        screen.keepScreenOn = scan
        if (scan && resumed && ready) scanner.start(preview.holder.surface) else scanner.stop()
    }

    override fun ok() {
        if (!allowed()) {
            ask()
        } else if (failed) {
            failed = false
            changed()
        }
    }

    override fun open(link: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (e: ActivityNotFoundException) {
            screen.say("No browser found")
        }
    }

    override fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("QR code", text))
        screen.say("Copied")
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // A held OK must not open a link the moment it appears.
        val held = event.repeatCount > 0 && keyCode != KeyEvent.KEYCODE_DPAD_UP && keyCode != KeyEvent.KEYCODE_DPAD_DOWN
        return (!held && screen.key(keyCode)) || super.onKeyDown(keyCode, event)
    }

    @SuppressLint("GestureBackNavigation") // the phone is Android 11, which sends Back here
    @Deprecated("Android 11 still sends Back here")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (!screen.back()) super.onBackPressed()
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        ready = width == FRAME_WIDTH && height == FRAME_HEIGHT
        changed()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        ready = false
        scanner.stop()
    }
}
