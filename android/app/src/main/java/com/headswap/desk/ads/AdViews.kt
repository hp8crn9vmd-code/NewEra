package com.headswap.desk.ads

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.headswap.desk.AppLog
import com.headswap.desk.dex.NewEraPalette

private fun Context.dp(v: Int) = (resources.displayMetrics.density * v + 0.5f).toInt()

/** Opens an ad link in the user's browser; the app itself never navigates to ad pages. */
internal fun openExternal(ctx: Context, url: String) {
    val uri = Uri.parse(url)
    if (uri.scheme != "https" && uri.scheme != "http") return
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
    }
}

/**
 * A WebView for third-party ad tags: JavaScript on, everything else off. Clicks open in the browser
 * only when the user actually tapped; redirects and pop-ups without a tap are dropped.
 */
internal object AdWeb {
    /** Height in CSS px (= dp here) of everything the tag drew. */
    const val HEIGHT_JS = "(function(){var m=0,e=document.body.getElementsByTagName('*');" +
        "for(var i=0;i<e.length;i++){var r=e[i].getBoundingClientRect();if(r.width>0&&r.height>0&&r.bottom>m)m=r.bottom}" +
        "return Math.ceil(m)})()"

    /** Filled = the tag drew an ad frame or picture, or (for inline slots) the page grew to a visible height. */
    private fun fillJs(frameOnly: Boolean) = "(function(){var f=document.querySelectorAll('iframe,img');" +
        "for(var i=0;i<f.length;i++){var r=f[i].getBoundingClientRect();if(r.width>=20&&r.height>=20)return 1}" +
        (if (frameOnly) "return 0" else "var b=document.body;return b&&Math.max(b.scrollHeight,b.offsetHeight)>=20?1:0") + "})()"

    @SuppressLint("SetJavaScriptEnabled")
    fun create(ctx: Context, baseUrl: String, frameOnly: Boolean = false, onFilled: () -> Unit): WebView = WebView(ctx).apply {
        setBackgroundColor(Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(true)
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // Sub-frames (the ad iframes themselves) load normally; the top page never leaves the tag.
                if (!request.isForMainFrame) return false
                if (request.hasGesture()) openExternal(view.context, request.url.toString())
                return true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                val h = Handler(Looper.getMainLooper())
                var done = false
                val js = fillJs(frameOnly)
                for (delay in longArrayOf(800, 1_500, 2_500, 4_000, 5_500)) h.postDelayed({
                    if (done || view.parent == null) return@postDelayed
                    view.evaluateJavascript(js) { v ->
                        if (!done && v?.trim() == "1") { done = true; onFilled() }
                    }
                }, delay)
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                if (!isUserGesture) return false
                // Catch the first address the new window wants, hand it to the browser, discard the window.
                val sink = WebView(view.context)
                sink.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                        openExternal(view.context, r.url.toString())
                        v.destroy()
                        return true
                    }
                }
                (resultMsg.obj as WebView.WebViewTransport).webView = sink
                resultMsg.sendToTarget()
                return true
            }
        }
    }

    fun load(web: WebView, unit: AdUnit.Web, baseUrl: String, centered: Boolean = false) {
        val layout = if (centered) "html,body{height:100%}body{display:flex;align-items:center;justify-content:center}"
            // Native (tall) ads style their text for a light page; give them one, so they stay readable in the
            // dark theme. Plain banners are pictures and keep the transparent page.
            else if (unit.heightDp >= 120) "body{background:#ffffff;color:#111;border-radius:10px}" else ""
        val page = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<style>html,body{margin:0;padding:0;background:transparent;overflow:hidden;text-align:center}$layout</style>" +
            "</head><body>${unit.html}</body></html>"
        web.loadDataWithBaseURL(baseUrl, page, "text/html", "utf-8", null)
    }
}

/**
 * One ad slot on the home page. It takes no space until it has something to show: a sponsor card at once,
 * a web ad only after the tag actually filled, so an empty network never leaves a gap.
 */
internal class AdSlotView(ctx: Context, private val labelFor: (AdUnit) -> String) : LinearLayout(ctx) {
    private var shownId: String? = null
    private var pending: Pair<AdUnit.Web, String>? = null
    private var web: WebView? = null

    init {
        orientation = VERTICAL
        visibility = GONE
        background = GradientDrawable().apply {
            setColor(NewEraPalette.surface)
            cornerRadius = ctx.dp(16).toFloat()
            setStroke(ctx.dp(1), NewEraPalette.outline)
        }
    }

    val isShowingSomething: Boolean get() = shownId != null

    fun show(unit: AdUnit?, language: String, baseUrl: String) {
        if (unit != null && unit.id == shownId) return
        clear()
        if (unit == null) return
        shownId = unit.id
        when (unit) {
            is AdUnit.Sponsor -> {
                addLabel(unit)
                addText(AdConfig.pick(unit.title, language) ?: "", 16f, true)
                AdConfig.pick(unit.text, language)?.let { addText(it, 14f, false) }
                addView(Button(context).apply {
                    text = AdConfig.pick(unit.cta, language) ?: "Learn more"
                    isAllCaps = false
                    textSize = 15f
                    setTextColor(NewEraPalette.textPrimary)
                    stateListAnimator = null
                    backgroundTintList = null
                    background = GradientDrawable().apply {
                        cornerRadius = context.dp(12).toFloat()
                        setStroke(context.dp(1), NewEraPalette.outline)
                    }
                    minHeight = context.dp(44)
                    setOnClickListener { openExternal(context, unit.url) }
                }, LayoutParams(-1, -2).apply { topMargin = context.dp(8) })
                reveal()
            }
            is AdUnit.Web -> {
                // Zero height but laid out, so tick() can tell when its place scrolls into view.
                pending = unit to baseUrl
                setPadding(0, 0, 0, 0)
                (layoutParams as? MarginLayoutParams)?.let { it.topMargin = 0; layoutParams = it }
                visibility = VISIBLE
            }
        }
    }

    /** Called often while the home page is visible: starts a waiting web ad once its place scrolls into view. */
    fun tick() {
        val (unit, baseUrl) = pending ?: return
        if (!isAttachedToWindow || !(parent as View).isShown) return
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        if (loc[1] > resources.displayMetrics.heightPixels) return
        pending = null
        addLabel(unit)
        lateinit var w: WebView
        w = AdWeb.create(context, baseUrl) {
            // Fit the slot to what the tag actually drew, so a short ad leaves no empty band below it.
            w.evaluateJavascript(AdWeb.HEIGHT_JS) { v ->
                val h = v?.trim()?.toDoubleOrNull()?.toInt() ?: 0
                if (h > 0 && web === w) {
                    w.layoutParams = w.layoutParams.apply { height = context.dp(h.coerceIn(50, unit.heightDp.coerceAtLeast(50))) }
                }
                if (web === w) reveal()
            }
        }
        web = w
        addView(w, LayoutParams(-1, context.dp(unit.heightDp)))
        // Laid out but folded to one pixel and transparent until the tag fills.
        visibility = VISIBLE
        alpha = 0f
        setPadding(0, 0, 0, 0)
        (layoutParams as? MarginLayoutParams)?.let { it.height = 1; it.topMargin = 0; layoutParams = it }
        AdWeb.load(w, unit, baseUrl)
    }

    fun clear() {
        web?.let { removeView(it); it.destroy() }
        web = null
        pending = null
        shownId = null
        removeAllViews()
        alpha = 1f
        (layoutParams as? MarginLayoutParams)?.let { it.height = ViewGroup.LayoutParams.WRAP_CONTENT; layoutParams = it }
        visibility = GONE
    }

    private fun reveal() {
        setPadding(context.dp(16), context.dp(10), context.dp(16), context.dp(14))
        (layoutParams as? MarginLayoutParams)?.let {
            it.height = ViewGroup.LayoutParams.WRAP_CONTENT
            it.topMargin = context.dp(12)
            layoutParams = it
        }
        alpha = 1f
        visibility = VISIBLE
    }

    private fun addLabel(unit: AdUnit) = addText(labelFor(unit), 11f, false).apply { letterSpacing = 0.06f }

    private fun addText(value: String, size: Float, bold: Boolean): TextView = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(if (bold) NewEraPalette.textPrimary else NewEraPalette.textSecondary)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, context.dp(2), 0, context.dp(2))
        this@AdSlotView.addView(this, LayoutParams(-1, -2))
    }
}

/**
 * Full-screen web ad. The close button works from the first moment; if the tag does not fill within a
 * few seconds the screen closes by itself.
 */
internal class FullscreenAd(private val activity: Activity) {
    private var dialog: Dialog? = null

    val showing: Boolean get() = dialog?.isShowing == true

    fun show(unit: AdUnit.Web, baseUrl: String, onFilled: () -> Unit) {
        if (showing || activity.isFinishing) return
        val ctx = activity
        val root = FrameLayout(ctx).apply { setBackgroundColor(NewEraPalette.background) }
        var filled = false
        val web = AdWeb.create(ctx, baseUrl, frameOnly = true) { filled = true; onFilled() }
        root.addView(web, FrameLayout.LayoutParams(-1, -1).apply { topMargin = ctx.dp(56) })
        root.addView(TextView(ctx).apply {
            text = "Ad"
            textSize = 12f
            setTextColor(NewEraPalette.textSecondary)
            gravity = Gravity.CENTER_VERTICAL
        }, FrameLayout.LayoutParams(-2, ctx.dp(56), Gravity.TOP or Gravity.START).apply { marginStart = ctx.dp(20) })
        root.addView(Button(ctx).apply {
            text = "Close  ✕"
            isAllCaps = false
            textSize = 15f
            setTextColor(NewEraPalette.textPrimary)
            stateListAnimator = null
            backgroundTintList = null
            background = GradientDrawable().apply {
                cornerRadius = ctx.dp(20).toFloat()
                setColor(NewEraPalette.surfaceRaised)
            }
            contentDescription = "Close ad"
            setOnClickListener { dismiss() }
        }, FrameLayout.LayoutParams(-2, ctx.dp(44), Gravity.TOP or Gravity.END).apply {
            topMargin = ctx.dp(6); marginEnd = ctx.dp(12)
        })
        val d = Dialog(ctx, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen).apply {
            setContentView(root)
            setCancelable(true)
            setOnDismissListener { web.destroy(); dialog = null }
        }
        dialog = d
        d.show()
        AdWeb.load(web, unit, baseUrl, centered = true)
        Handler(Looper.getMainLooper()).postDelayed({
            if (!filled && dialog === d) { AppLog.i("ads: full-screen ad did not fill, closed", ui = false); dismiss() }
        }, 6_000)
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }
}
