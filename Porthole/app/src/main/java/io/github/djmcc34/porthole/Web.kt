package io.github.djmcc34.porthole

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream

/** How the web view is set up: what pages may do, which is as little as possible. */
@SuppressLint("SetJavaScriptEnabled")
fun MainActivity.setUp(web: WebView) {
    web.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        javaScriptCanOpenWindowsAutomatically = false
        setSupportMultipleWindows(true) // so that pop-ups come to onCreateWindow, to be refused
        setGeolocationEnabled(false)
        mediaPlaybackRequiresUserGesture = true
        // A page with no phone layout is laid out at the screen's width, not as a shrunken desktop page.
        useWideViewPort = false
        loadWithOverviewMode = false
        builtInZoomControls = true
        displayZoomControls = false
    }
    web.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
    web.setDownloadListener { _, _, _, _, _ -> note("Downloads are blocked") }

    web.webViewClient = object : WebViewClient() {
        private var upgraded = ""
        private var upgradedAt = 0L

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            return when (request.url.scheme?.lowercase()) {
                "https" -> false
                "about", "data", "blob" -> request.isForMainFrame
                "http" -> {
                    if (request.isForMainFrame) {
                        // A site that keeps sending us back to http has nothing encrypted to offer.
                        val now = SystemClock.uptimeMillis()
                        if (url == upgraded && now - upgradedAt < 5000) {
                            note("This site isn't encrypted. Not opened.")
                        } else {
                            upgraded = url
                            upgradedAt = now
                            view.loadUrl("https://" + url.substringAfter("://"))
                        }
                    }
                    true
                }
                else -> {
                    note("Blocked: opens another app")
                    true
                }
            }
        }

        // Nothing is fetched from known ad addresses. The page itself always is: opening it was asked for.
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.isForMainFrame || !Ads.blocked(request.url.host.orEmpty(), (application as App).ads)) return null
            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
        }

        // Certificate checks stay as they are: refuse, and say so.
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            failed("Unsafe certificate. Not opened.")
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) failed("Couldn't open the page")
        }

        override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) = scaled(newScale)

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = started()

        override fun onPageFinished(view: WebView, url: String) {
            // Let * zoom pages that ask not to be zoomed.
            view.evaluateJavascript(
                "(function(){var m=document.querySelector('meta[name=viewport]');if(m)m.content=m.content" +
                    ".replace(/user-scalable\\s*=\\s*[^,;]*/,'user-scalable=yes')" +
                    ".replace(/maximum-scale\\s*=\\s*[^,;]*/,'maximum-scale=5')})()",
                null,
            )
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            rendererGone()
            return true
        }
    }

    web.webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = progress(newProgress)

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            callback.onReceiveValue(null)
            note("Uploads are blocked")
            return true
        }

        /** A pressed link that wants a new window opens here instead. Anything else is a pop-up. */
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture) return false
            val link = Handler(Looper.getMainLooper()) { message ->
                val url = message.data.getString("url")
                if (url != null && url.startsWith("http")) {
                    view.loadUrl("https://" + url.substringAfter("://"))
                } else {
                    note("Pop-up blocked")
                }
                true
            }
            view.requestFocusNodeHref(link.obtainMessage())
            return false
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            callback.invoke(origin, false, false)
            note("Location is blocked")
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            request.deny()
            note("Camera and microphone are blocked")
        }

        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult) = refuse(result)
        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult) = refuse(result)
        override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String?, result: JsPromptResult) =
            refuse(result)

        override fun onJsBeforeUnload(view: WebView, url: String, message: String, result: JsResult): Boolean {
            result.confirm()
            return true
        }

        private fun refuse(result: JsResult): Boolean {
            result.cancel()
            note("Pop-up blocked")
            return true
        }

        // Pages' messages stay out of the phone's log.
        override fun onConsoleMessage(message: ConsoleMessage) = true

        override fun onShowCustomView(view: View, callback: CustomViewCallback) = enterVideo(view, callback)
        override fun onHideCustomView() = exitVideo()
    }
}
