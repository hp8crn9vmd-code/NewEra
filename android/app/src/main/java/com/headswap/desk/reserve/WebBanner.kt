package com.headswap.desk.reserve

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * A banner that is a page. The code in it comes from others, so it gets a picture and a tap and nothing more: it reaches no
 * file, no function of NewEra, no camera, microphone or place, and it opens no window, no message and no download. Only a
 * tap of the person leads out of it, into the browser. [answered] says once whether an ad came. Main thread only.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
internal class WebBanner(private val host: Activity, page: String, personal: Boolean, private val mayLeave: () -> Boolean,
    private val answerMs: Long = ANSWER_MS, private val answered: (Boolean) -> Unit) : WebView(host) {
    private val since = SystemClock.elapsedRealtime()
    private var open = true
    private var told = false
    private var touchedAt = 0L
    private val look = Runnable { look() }

    init {
        with(settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            // A link for a new window then arrives in shouldOverrideUrlLoading like any other.
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, personal)
        setBackgroundColor(Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isLongClickable = false
        setOnLongClickListener { true }
        contentDescription = "Advertisement"
        setDownloadListener { _, _, _, _, _ -> }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return request.url.scheme !in FRAMES
                val tapped = touchedAt > 0 && SystemClock.elapsedRealtime() - touchedAt < TAP_MS
                if (WebBannerPolicy.leaves(request.url.scheme, request.hasGesture(), tapped) && mayLeave()) { touchedAt = 0; leave(request.url) }
                return true
            }
            /** Without an answer here Android would end NewEra together with the page, and a trip with it. */
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { gone(); return true }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean { result.cancel(); return true }
            override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean { result.cancel(); return true }
            override fun onJsBeforeUnload(view: WebView, url: String?, message: String?, result: JsResult): Boolean { result.confirm(); return true }
            override fun onJsPrompt(view: WebView, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean { result.cancel(); return true }
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)
        }
        loadDataWithBaseURL(Adsterra.SITE, page, "text/html", "utf-8", null)
        postDelayed(look, LOOK_MS)
    }

    private fun tell(came: Boolean) { if (!told && open) { told = true; answered(came) } }

    /** The code writes the ad into the page, or nothing when there is none. What is inside the frame of the ad stays its own. */
    private fun look() {
        if (!open || told) return
        if (SystemClock.elapsedRealtime() - since > answerMs) return tell(false)
        evaluateJavascript(THERE) { there -> if (there == "true") tell(true) else if (open && !told) postDelayed(look, LOOK_MS) }
    }

    private fun gone() { if (told) { if (open) answered(false) } else tell(false) }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) touchedAt = SystemClock.elapsedRealtime()
        return super.onTouchEvent(event)
    }

    private fun leave(page: Uri) {
        runCatching { host.startActivity(Intent(Intent.ACTION_VIEW, page).addCategory(Intent.CATEGORY_BROWSABLE)) }
    }

    fun show(on: Boolean) {
        val next = if (on) View.VISIBLE else View.INVISIBLE
        if (visibility != next) { visibility = next; if (on) onResume() else if (told) onPause() }
    }

    fun close() {
        open = false
        removeCallbacks(look)
        stopLoading()
        destroy()
    }

    private companion object {
        const val ANSWER_MS = 20_000L
        const val LOOK_MS = 500L
        const val TAP_MS = 3_000L
        /** What the frames of an ad may load. An address that would start an app is none of it. */
        val FRAMES = setOf("https", "http", "about", "data", "blob")
        const val THERE = "(function(){var f=document.querySelectorAll('iframe,img,a,canvas,video');for(var i=0;i<f.length;i++){" +
            "var r=f[i].getBoundingClientRect();if(r.width>=100&&r.height>=30)return true}return false})()"
    }
}

internal object WebBannerPolicy {
    /** An ad may only lead to a page, and only by the finger of the person. */
    fun leaves(scheme: String?, gesture: Boolean, tapped: Boolean) = (scheme == "https" || scheme == "http") && gesture && tapped
}
