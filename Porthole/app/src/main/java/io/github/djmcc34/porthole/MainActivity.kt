package io.github.djmcc34.porthole

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

// The phone is Android 11: Back arrives as a key, and the manifest keeps it that way on newer ones.
@SuppressLint("GestureBackNavigation")
class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var root: FrameLayout
    private lateinit var start: LinearLayout
    private lateinit var address: EditText
    private lateinit var list: ListView
    private lateinit var startBar: TextView
    private lateinit var page: LinearLayout
    private lateinit var web: WebView
    private lateinit var pageBar: TextView
    private lateinit var arrow: PointerView
    private lateinit var where: TextView // the address bar
    private lateinit var line: View // how far the page has loaded
    private var rows = emptyList<Pair<String, String>>() // the start screen's list: what it says, where it goes
    private lateinit var lock: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null
    private var video: View? = null
    private var videoDone: WebChromeClient.CustomViewCallback? = null
    private var entry: ((String) -> Unit)? = null // the PIN screen is up while this is set
    private var link: String? = null // from another app, to open once the PIN is right
    private var digits = ""
    private var prompt = ""
    private var cancel: (() -> Unit)? = null
    private var pressed = 0 // the key whose release we are waiting for
    private var moveX = 0
    private var moveY = 0
    private var movingSince = 0L
    private var zoom = 0
    private var scale = 0f // what the web view says it is showing at; 0 until it says
    private var loading = 100
    private var message: String? = null
    private var problem: String? = null // why this page is empty: stays until another one starts
    private var closing = false

    private val unit get() = resources.displayMetrics.widthPixels / 240f

    // === SECTION: Building the screens ===

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val test = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        // Blank in recent apps, and no screenshots. A test build can allow them, to check the screens.
        if (!(test && intent.getBooleanExtra("shots", false))) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        build()
        setContentView(root)
        hideBars()
        showStart()
        if (test) {
            intent.getStringExtra("page")?.let { name ->
                showPage()
                val html = assets.open(name).bufferedReader().use { it.readText() }
                web.loadDataWithBaseURL("https://porthole.test/", html, "text/html", "utf-8", null)
            }
            intent.getStringExtra("url")?.let { open(it) }
            if (intent.getBooleanExtra("stats", false)) handler.post(videoStats)
        }
        if (store.pin != null) unlock()
        if (savedInstanceState == null) follow(intent)
    }

    /** A link another app asked to have opened. With a PIN set it waits behind the lock. */
    private fun follow(intent: Intent) {
        // Reopened from recent apps: don't bring an old page back.
        if (intent.action != Intent.ACTION_VIEW || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val url = Address.fromLink(intent.dataString) ?: return
        if (entry != null && store.pin != null) {
            link = url
            return
        }
        if (entry != null) closeLock()
        dialog?.dismiss()
        exitVideo()
        open(url)
    }

    /** Test builds, on request: how many video frames were shown and dropped, for the log. No addresses. */
    private val videoStats = object : Runnable {
        override fun run() {
            web.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(!v)return 'no video';" +
                    "var q=v.getVideoPlaybackQuality();return v.videoWidth+'x'+v.videoHeight+' t='+v.currentTime.toFixed(1)+" +
                    "' paused='+v.paused+' frames='+q.totalVideoFrames+' dropped='+q.droppedVideoFrames})()",
            ) { Log.i("PortholeStats", it) }
            handler.postDelayed(this, 5000)
        }
    }

    private fun px(size: Int) = (size * unit).toInt()

    private fun text(size: Float, value: String = "") = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(Look.INK)
        setPadding(px(6), px(2), px(6), px(2))
    }

    private fun build() {
        address = EditText(this).apply {
            hint = "Search or type URL"
            isSingleLine = true
            textSize = 14f
            setTextColor(Look.INK)
            setHintTextColor(Look.FAINT)
            background = Look.rounded(Look.PILL, 20 * unit)
            setPadding(px(12), px(6), px(12), px(6))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
                EditorInfo.IME_FLAG_NO_EXTRACT_UI
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setOnEditorActionListener { _, _, _ -> go(); true }
            setOnFocusChangeListener { _, has -> background = Look.rounded(if (has) Look.PILL_CHOSEN else Look.PILL, 20 * unit) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) = fill()
            })
        }
        list = ListView(this).apply {
            divider = null
            setOnItemClickListener { _, _, position, _ -> rows.getOrNull(position)?.let { pick(it.second) } }
        }
        startBar = text(11f).apply {
            gravity = Gravity.CENTER
            setTextColor(Look.FAINT)
            setSingleLine()
        }
        start = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Look.PAGE)
            addView(text(20f, "Porthole").apply { gravity = Gravity.CENTER; setTextColor(Look.FAINT) })
            addView(address, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(px(8), px(4), px(8), px(6)) })
            addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(startBar, MATCH_PARENT, WRAP_CONTENT)
        }
        web = WebView(this)
        setUp(web)
        where = text(13f).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            background = Look.rounded(Look.PILL, 20 * unit)
            compoundDrawablePadding = px(4)
            setPadding(px(10), 0, px(8), 0)
        }
        val top = LinearLayout(this).apply {
            setPadding(px(4), px(3), 0, px(2))
            addView(where, LinearLayout.LayoutParams(0, px(26), 1f))
            addView(text(18f, "\u22EE").apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, 0) }, px(26), px(26))
        }
        line = View(this).apply {
            setBackgroundColor(Look.BLUE)
            pivotX = 0f
            visibility = View.INVISIBLE
        }
        pageBar = text(12f).apply {
            setTextColor(Color.WHITE)
            background = Look.rounded(Look.INK, 6 * unit)
            setPadding(px(8), px(5), px(8), px(5))
            visibility = View.GONE
        }
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Look.PAGE)
            addView(top, MATCH_PARENT, WRAP_CONTENT)
            addView(line, MATCH_PARENT, px(2))
            val view = FrameLayout(this@MainActivity)
            view.addView(web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            view.addView(
                pageBar,
                FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(px(4), 0, px(4), px(4)) },
            )
            addView(view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        arrow = PointerView(this)
        lock = text(16f).apply {
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            isFocusable = true
            isFocusableInTouchMode = true
            visibility = View.GONE
        }
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            listOf(start, page, arrow, lock).forEach { addView(it, MATCH_PARENT, MATCH_PARENT) }
        }
    }

    /** Where the page begins, under the address bar. */
    private val pageTop get() = (web.parent as View).top

    // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
    private fun hideBars() {
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        @Suppress("DiscouragedApi")
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE
    }

    // === SECTION: Start screen and page ===

    private fun showStart(typeNow: Boolean = false) {
        stopMoving()
        web.onPause()
        page.visibility = View.GONE
        arrow.visibility = View.GONE
        start.visibility = View.VISIBLE
        startBar.text = HINT
        fill()
        // Bookmarks first: a focused box makes the phone's keypad type, and Back delete.
        if (typeNow || rows.isEmpty()) address.requestFocus() else list.requestFocus()
    }

    /** The list under the box: bookmarks, or while something is typed, what it could mean. */
    private fun fill() {
        val typed = address.text.toString()
        rows = if (typed.isBlank()) store.bookmarks.map { it.title to it.url } else Address.suggestions(typed)
        list.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, rows.map { it.first }) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup) =
                (super.getView(position, convertView, parent) as TextView).apply {
                    textSize = 14f
                    setTextColor(Look.INK)
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(px(10), 0, px(8), 0)
                    minHeight = px(32)
                    minimumHeight = px(32)
                    compoundDrawablePadding = px(8)
                    val letter = Address.host(rows[position].second).removePrefix("www.").take(1).uppercase()
                    setCompoundDrawables(Disc(if (typed.isBlank()) letter else "\u203A", px(20)), null, null, null)
                }
        }
    }

    private fun pick(url: String) {
        address.setText("")
        open(url)
    }

    private fun showPage() {
        start.visibility = View.GONE
        page.visibility = View.VISIBLE
        arrow.visibility = View.VISIBLE
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0)
        web.requestFocus()
        web.onResume()
        if (arrow.atX == 0f && arrow.atY == 0f) arrow.moveTo(120 * unit, 140 * unit)
        status()
    }

    private fun open(url: String) {
        showPage()
        web.loadUrl(url)
    }

    private fun go() {
        val url = Address.toUrl(address.text.toString()) ?: return
        address.setText("")
        open(url)
    }

    fun started() {
        problem = null
        zoom = 0
        status()
    }

    fun progress(percent: Int) {
        loading = percent
        status()
    }

    fun failed(why: String) {
        problem = why
        status()
    }

    /** A short message along the bottom. */
    fun note(text: String) {
        message = text
        status()
        handler.removeCallbacks(forget)
        handler.postDelayed(forget, 3000)
    }

    private val forget = Runnable {
        message = null
        startBar.text = HINT
        status()
    }

    private fun status() {
        val at = web.url.orEmpty()
        where.text = Address.host(at).ifEmpty { "Search or type URL" }
        where.setCompoundDrawablesRelativeWithIntrinsicBounds(if (at.startsWith("https://")) R.drawable.ic_lock else 0, 0, 0, 0)
        line.visibility = if (loading < 100) View.VISIBLE else View.INVISIBLE
        line.scaleX = loading / 100f
        val words = message ?: problem
        pageBar.text = words
        pageBar.visibility = if (words == null) View.GONE else View.VISIBLE
        message?.let { startBar.text = it }
    }

    fun rendererGone() {
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        recreate()
    }

    // === SECTION: Keys ===

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        if (code in PASS) return super.dispatchKeyEvent(event)
        if (down && event.repeatCount == 0) pressed = code
        val released = !down && pressed == code // not the tail of a press that began on another screen
        return when {
            entry != null -> {
                if (down && event.repeatCount == 0) pinKey(code)
                true
            }
            code in MENU_KEYS -> {
                if (released) showMenu()
                true
            }
            video != null -> videoKey(code, down, released) || super.dispatchKeyEvent(event)
            page.visibility == View.VISIBLE -> pageKey(code, down, released, event) || super.dispatchKeyEvent(event)
            code == KeyEvent.KEYCODE_BACK -> {
                if (released) close()
                true
            }
            code == KeyEvent.KEYCODE_DPAD_CENTER && address.hasFocus() -> {
                if (released) go()
                true
            }
            else -> super.dispatchKeyEvent(event)
        }
    }

    private fun typing() = getSystemService(InputMethodManager::class.java).isAcceptingText

    private fun pageKey(code: Int, down: Boolean, released: Boolean, event: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            -> move(code, down, event)
            KeyEvent.KEYCODE_DPAD_CENTER -> if (released) tap()
            KeyEvent.KEYCODE_ENTER -> if (typing()) return false else if (released) tap()
            KeyEvent.KEYCODE_BACK -> if (released) {
                if (web.canGoBack()) web.goBack() else showStart()
            }
            KeyEvent.KEYCODE_2 -> if (typing()) return false else if (down) wheel(PAGE, 0f)
            KeyEvent.KEYCODE_8 -> if (typing()) return false else if (down) wheel(-PAGE, 0f)
            KeyEvent.KEYCODE_STAR -> if (typing()) return false else if (released) zoom()
            else -> return false
        }
        return true
    }

    private fun videoKey(code: Int, down: Boolean, released: Boolean): Boolean {
        showArrow()
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            -> move(code, down, null)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (released) tap()
            KeyEvent.KEYCODE_BACK -> if (released) exitVideo()
            KeyEvent.KEYCODE_4 -> if (released) script("v.currentTime-=10")
            KeyEvent.KEYCODE_6 -> if (released) script("v.currentTime+=10")
            KeyEvent.KEYCODE_5 -> if (released) script("v.paused?v.play():v.pause()")
            KeyEvent.KEYCODE_STAR -> if (released) rotate()
            else -> return false
        }
        return true
    }

    // Reaches a video in the page itself, not one inside another site's frame: there, use the pointer.
    private fun script(action: String) =
        web.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){$action}})()", null)

    // === SECTION: Pointer, scrolling, pressing, zoom ===

    private fun move(code: Int, down: Boolean, event: KeyEvent?) {
        if (!down) return stopMoving()
        if (event != null && event.repeatCount > 0) return
        moveX = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else 0
        moveY = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else if (code == KeyEvent.KEYCODE_DPAD_DOWN) 1 else 0
        movingSince = SystemClock.uptimeMillis()
        handler.removeCallbacks(mover)
        step(8f)
        handler.postDelayed(mover, 200)
    }

    private fun stopMoving() {
        handler.removeCallbacks(mover)
    }

    /** Held down: keeps going, and faster after a moment. */
    private val mover = object : Runnable {
        override fun run() {
            step(if (SystemClock.uptimeMillis() - movingSince > 800) 9f else 4f)
            handler.postDelayed(this, 30)
        }
    }

    private fun step(size: Float) {
        val width = root.width.toFloat()
        val height = (video?.height ?: root.height).toFloat()
        val x = arrow.atX + moveX * size * unit
        val y = arrow.atY + moveY * size * unit
        // Pushing against an edge scrolls that way.
        if (video == null && (x < 0 || x > width - 1 || y < 0 || y > height - 1)) {
            if (moveX != 0 && web.canScrollHorizontally(moveX)) {
                web.scrollBy((moveX * size * unit * 2).toInt(), 0)
            } else {
                wheel(-moveY * NOTCH / 4, moveX * NOTCH / 4)
            }
        }
        arrow.moveTo(x.coerceIn(0f, width - 1), y.coerceIn(0f, height - 1))
    }

    /** A mouse wheel turn under the pointer: scrolls the page, or the list inside it that is there. */
    private fun wheel(up: Float, right: Float) {
        val now = SystemClock.uptimeMillis()
        val pointer = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val at = MotionEvent.PointerCoords().apply {
            x = arrow.atX
            y = (arrow.atY - pageTop).coerceAtLeast(1f)
            setAxisValue(MotionEvent.AXIS_VSCROLL, up)
            setAxisValue(MotionEvent.AXIS_HSCROLL, right)
        }
        val event = MotionEvent.obtain(
            now, now, MotionEvent.ACTION_SCROLL, 1, arrayOf(pointer), arrayOf(at),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0,
        )
        web.dispatchGenericMotionEvent(event)
        event.recycle()
    }

    private fun tap() {
        val target = video ?: web
        val x = arrow.atX
        var y = arrow.atY
        if (video == null) {
            if (y < pageTop) return pressBar(x)
            y -= pageTop
        }
        val start = SystemClock.uptimeMillis()
        fun touch(action: Int) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            target.dispatchTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN)
        handler.postDelayed({ touch(MotionEvent.ACTION_UP) }, 60)
    }

    /** Normal, bigger, the whole width of the page, and round again. */
    private fun zoom() {
        zoom = (zoom + 1) % 3
        val normal = resources.displayMetrics.density
        when (zoom) {
            1 -> web.zoomBy(1.5f)
            2 -> web.zoomBy(0.02f) // as far out as the page allows
            else -> web.zoomBy((normal / (if (scale > 0) scale else normal)).coerceIn(0.02f, 50f))
        }
        note("Zoom: " + listOf("normal", "bigger", "whole page")[zoom])
    }

    fun scaled(now: Float) {
        scale = now
    }

    /** OK on the address bar: the dots open the menu, the rest is for a new address. */
    private fun pressBar(x: Float) = if (x > root.width - 30 * unit) showMenu() else showStart(typeNow = true)

    // === SECTION: Full screen video ===

    fun enterVideo(view: View, done: WebChromeClient.CustomViewCallback) {
        if (video != null || entry != null) return done.onCustomViewHidden()
        stopMoving()
        video = view
        videoDone = done
        root.addView(view, root.indexOfChild(arrow), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.keepScreenOn = true
        hideBars()
        showArrow()
    }

    fun exitVideo() {
        val view = video ?: return
        val done = videoDone
        video = null
        videoDone = null
        root.removeView(view)
        root.keepScreenOn = false
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        handler.removeCallbacks(hideArrow)
        arrow.arrowShown = true
        arrow.moveTo(120 * unit, 140 * unit)
        done?.onCustomViewHidden()
        web.requestFocus()
    }

    private val hideArrow = Runnable { arrow.arrowShown = false }

    private fun showArrow() {
        arrow.arrowShown = true
        handler.removeCallbacks(hideArrow)
        handler.postDelayed(hideArrow, 2500)
    }

    private fun rotate() {
        requestedOrientation = if (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        arrow.moveTo(40 * unit, 40 * unit)
    }

    // === SECTION: Menus ===

    private fun showMenu() {
        stopMoving()
        val items = ArrayList<Pair<String, () -> Unit>>()
        fun item(name: String, action: () -> Unit) = items.add(name to action)
        if (video != null) {
            item("Leave full screen") { exitVideo() }
            item("Turn sideways / upright") { rotate() }
        } else if (page.visibility == View.VISIBLE) {
            val site = web.url?.let(Address::site)
            item("New address") { showStart(typeNow = true) }
            item("Bookmark this page") { addBookmark() }
            item("Reload") { web.reload() }
            if (site != null) {
                item("Stay signed in: " + if (site in store.sites) "On" else "Off") { toggleSite(site) }
            }
        } else {
            if (address.text.isNotBlank()) item("Go") { go() }
            if (web.url != null) item("Back to page") { showPage() }
            val chosen = list.selectedItemPosition
            val bookmarks = store.bookmarks
            if (address.text.isBlank() && list.hasFocus() && chosen in bookmarks.indices) {
                item("Delete bookmark") {
                    confirm("Delete \"${bookmarks[chosen].title}\"?") {
                        store.bookmarks = bookmarks.filterIndexed { i, _ -> i != chosen }
                        showStart()
                    }
                }
            }
            if (store.sites.isNotEmpty()) item("Signed-in sites") { showSites() }
            if (store.pin == null) {
                item("Set a PIN") { newPin() }
            } else {
                item("Change PIN") { checkPin { newPin() } }
                item("Turn PIN off") {
                    checkPin {
                        store.pin = null
                        note("PIN is off")
                    }
                }
            }
        }
        item("Close and clear") { close() }
        item("Help") { show(AlertDialog.Builder(this).setTitle("Keys").setMessage(HELP).setPositiveButton("OK", null)) }
        show(AlertDialog.Builder(this).setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() })
        dialog?.window?.setGravity(Gravity.TOP or Gravity.END)
        dialog?.window?.setLayout(px(180), WRAP_CONTENT)
        dialog?.listView?.setSelection(0)
    }

    private fun show(builder: AlertDialog.Builder) {
        dialog?.dismiss()
        dialog = builder.create().apply {
            setOnKeyListener { open, code, event ->
                (code in MENU_KEYS).also { if (it && event.action == KeyEvent.ACTION_UP) open.dismiss() }
            }
            show()
        }
    }

    /** "No" is chosen to begin with. */
    private fun confirm(question: String, yes: () -> Unit) {
        show(AlertDialog.Builder(this).setMessage(question).setPositiveButton("Yes") { _, _ -> yes() }.setNegativeButton("No", null))
        dialog?.getButton(AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
    }

    private fun addBookmark() {
        val url = web.url?.takeIf { it.startsWith("https://") } ?: return note("Can't bookmark this page")
        val bookmarks = store.bookmarks
        if (bookmarks.any { it.url == url }) return note("Already bookmarked")
        store.bookmarks = bookmarks + Bookmark(web.title?.takeIf { it.isNotBlank() } ?: Address.host(url), url)
        note("Bookmarked")
    }

    private fun toggleSite(site: String) {
        if (site in store.sites) {
            store.sites = store.sites - site
            note("$site: signed out when you close")
        } else {
            store.sites = store.sites + site
            note("Staying signed in to $site")
        }
    }

    private fun showSites() {
        val sites = store.sites.sorted()
        show(
            AlertDialog.Builder(this).setTitle("Stay signed in (OK: remove)")
                .setItems(sites.toTypedArray()) { _, i ->
                    confirm("Stop staying signed in to ${sites[i]}?") { store.sites = store.sites - sites[i] }
                },
        )
    }

    // === SECTION: PIN ===

    private fun ask(question: String, onCancel: (() -> Unit)?, done: (String) -> Unit) {
        dialog?.dismiss()
        stopMoving()
        exitVideo()
        prompt = question
        digits = ""
        cancel = onCancel
        entry = done
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0)
        lock.visibility = View.VISIBLE
        lock.requestFocus() // away from any text box, so the digits come here
        drawPin()
    }

    private fun drawPin() {
        lock.text = "$prompt\n\n${"•".repeat(digits.length)}\n\nOK: done   Back: delete"
    }

    private fun pinKey(code: Int) {
        when (code) {
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> if (digits.length < 12) digits += code - KeyEvent.KEYCODE_0
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (digits.length >= 4) {
                val done = entry!!
                val pin = digits
                closeLock()
                done(pin)
                return
            }
            KeyEvent.KEYCODE_BACK -> if (digits.isNotEmpty()) {
                digits = digits.dropLast(1)
            } else {
                val leave = cancel
                if (leave == null) {
                    moveTaskToBack(true)
                } else {
                    closeLock()
                    leave()
                }
                return
            }
        }
        drawPin()
    }

    private fun closeLock() {
        entry = null
        digits = ""
        lock.visibility = View.GONE
        if (page.visibility == View.VISIBLE) web.requestFocus() else if (store.bookmarks.isEmpty()) address.requestFocus() else list.requestFocus()
    }

    /** Asks for the PIN and runs [right] if it is. Five wrong tries bring a wait. */
    private fun checkPin(question: String = "Enter PIN", locked: Boolean = false, right: () -> Unit) {
        ask(question, if (locked) null else ({})) { pin ->
            val wait = (store.waitUntil - System.currentTimeMillis()) / 1000
            when {
                wait > 0 -> checkPin("Too many tries. Wait $wait s", locked, right)
                Pin.seal(pin) == store.pin -> {
                    store.wrongPins = 0
                    right()
                }
                else -> {
                    store.wrongPins++
                    if (store.wrongPins >= 5) store.waitUntil = System.currentTimeMillis() + 30_000
                    checkPin("Wrong PIN", locked, right)
                }
            }
        }
    }

    private fun unlock() = checkPin(locked = true) {
        val waiting = link
        link = null
        if (waiting != null) open(waiting) else if (page.visibility == View.VISIBLE) web.onResume()
    }

    private fun newPin() {
        ask("New PIN (4 digits or more)", {}) { first ->
            ask("The same again", {}) { second ->
                if (first == second) {
                    store.pin = Pin.seal(first)
                    note("PIN set")
                } else {
                    note("They didn't match")
                }
            }
        }
    }

    // === SECTION: Leaving and closing ===

    /** A link while already running. Test builds also take an address as an extra. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) intent.getStringExtra("url")?.let { open(it) }
    }

    override fun onStart() {
        super.onStart()
        if (entry == null && page.visibility == View.VISIBLE) web.onResume()
    }

    override fun onStop() {
        super.onStop()
        if (closing) return
        dialog?.dismiss()
        stopMoving()
        web.onPause() // no sound from a page you can't see
        CookieManager.getInstance().flush() // or a kept sign-in is lost if the phone ends the app
        if (store.pin != null) unlock()
    }

    /** Clears everything not to be kept, then ends the process so the next start is fresh. */
    private fun close() {
        if (closing) return
        closing = true
        exitVideo()
        web.stopLoading()
        web.clearCache(true)
        WebStorage.getInstance().deleteAllData()
        val sites = store.sites
        Clean.cookies(this, sites) {
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
            Clean.files(this, sites)
            finishAndRemoveTask()
            handler.postDelayed({ Process.killProcess(Process.myPid()) }, 300)
        }
    }

    private companion object {
        const val HINT = "OK: open   Soft key: menu"
        const val PAGE = 3.5f // wheel notches for one press of 2 or 8: a bit over half a screen
        const val NOTCH = 1.5f // pushing the pointer against an edge moves a quarter of this each step
        val MENU_KEYS = setOf(KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU)
        val PASS = setOf(
            KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_CALL, KeyEvent.KEYCODE_ENDCALL,
        )
        const val HELP = "D-pad: move the pointer\nOK: press, or play\nTop bar: new address; \u22EE: menu\nType, then pick name.com, Search, Images or Videos under it\n2 / 8: scroll up / down\n" +
            "*: zoom\nBack: page before, then the start screen, then close\nSoft keys: menu\n\n" +
            "Full screen video: 5 play or pause, 4 / 6 back or on 10 s, * turn sideways.\n\n" +
            "Closing clears history, cache and cookies, except for sites you stay signed in to.\n\n" +
            "Known ad addresses are not loaded (AdAway list, CC BY 3.0)."
    }
}
