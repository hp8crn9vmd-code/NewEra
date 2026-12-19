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
    private val TEXT = String.format("%06X", NewEraPalette.textPrimary and 0xFFFFFF)

    /** Height in CSS px (= dp here) of everything the tag drew. */
    const val HEIGHT_JS = "(function(){var m=0,e=document.body.getElementsByTagName('*');" +
        "for(var i=0;i<e.length;i++){var r=e[i].getBoundingClientRect();if(r.width>0&&r.height>0&&r.bottom>m)m=r.bottom}" +
        "return Math.ceil(m)})()"

    /**
     * Filled = the tag drew something sizeable: an ad frame or picture, or any other element of at least
     * [minSide] px each way (Social Bar draws plain elements). Inline slots also count a page that grew.
     */
    private fun fillJs(frameOnly: Boolean): String {
        val minSide = if (frameOnly) 120 else 20
        return "(function(){var e=document.body?document.body.getElementsByTagName('*'):[];" +
            "for(var i=0;i<e.length;i++){var t=e[i].tagName;if(t=='SCRIPT'||t=='STYLE'||t=='NOSCRIPT')continue;" +
            "var r=e[i].getBoundingClientRect();if(r.width>=$minSide&&r.height>=$minSide)return 1;" +
            "if((t=='IFRAME'||t=='IMG')&&r.width>=20&&r.height>=20)return 1}" +
            (if (frameOnly) "return 0" else "var b=document.body;return b&&Math.max(b.scrollHeight,b.offsetHeight)>=20?1:0") + "})()"
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun create(ctx: Context, baseUrl: String, frameOnly: Boolean = false, onFilled: () -> Unit): WebView = WebView(ctx).apply {
        // A tag may finish loading more than once (document.write, redirects); report the fill only once.
        var filled = false
        val js = fillJs(frameOnly)
        val h = Handler(Looper.getMainLooper())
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
                for (delay in longArrayOf(800, 1_500, 2_500, 4_000, 5_500, 7_000)) h.postDelayed({
                    if (filled || view.parent == null) return@postDelayed
                    view.evaluateJavascript(js) { v ->
                        if (!filled && v?.trim() == "1") { filled = true; onFilled() }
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
                // A window that never navigates is discarded too.
                Handler(Looper.getMainLooper()).postDelayed({ runCatching { sink.destroy() } }, 10_000)
                return true
            }
        }
    }

    fun load(web: WebView, unit: AdUnit.Web, baseUrl: String, centered: Boolean = false) {
        val layout = if (centered) "html,body{height:100%}body{display:flex;align-items:center;justify-content:center}"
            // Native ads render their own text in this page: give it the app's type and colours so the card
            // reads as part of NewEra's dark theme. Banners are pictures in their own frame and are unaffected.
            else "body,body *{font-family:sans-serif!important;color:#$TEXT!important;background-color:transparent!important}" +
                "body a{text-decoration:none!important}body img{border-radius:10px;max-width:100%}"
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
        val wasHidden = visibility != VISIBLE || alpha < 1f
        setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(14))
        (layoutParams as? MarginLayoutParams)?.let {
            it.height = ViewGroup.LayoutParams.WRAP_CONTENT
            it.topMargin = context.dp(12)
            layoutParams = it
        }
        visibility = VISIBLE
        if (wasHidden) { alpha = 0f; animate().alpha(1f).setDuration(220).start() } else alpha = 1f
    }

    /** Same look as the home page's section captions ("OPTIONS"), so the ad reads as a labelled card. */
    private fun addLabel(unit: AdUnit) = addText(labelFor(unit), 12f, true).apply {
        setTextColor(NewEraPalette.textSecondary)
        letterSpacing = 0.08f
        setPadding(0, context.dp(2), 0, context.dp(6))
    }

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

    /**
     * [title] and [subtitle] confirm what the user just did, so the screen reads as a confirmation with a
     * sponsor rather than an interruption.
     */
    fun show(
        unit: AdUnit.Web, baseUrl: String, title: String, subtitle: String,
        primary: String, primaryAfterSeconds: Int,
        doneTitle: String, doneSubtitle: String,
        onFilled: () -> Unit, onPrimary: () -> Unit, onClose: () -> Unit, onNoFill: () -> Unit,
    ) {
        if (showing || activity.isFinishing) { onClose(); return }
        var outcome: (() -> Unit)? = null
        val finish = { then: () -> Unit -> if (outcome == null) outcome = then; dismiss() }
        val ctx = activity
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(NewEraPalette.background)
            setPadding(ctx.dp(20), ctx.dp(12), ctx.dp(20), ctx.dp(20))
        }
        // Top bar: what this is, and a Close that works from the first moment.
        val bar = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        bar.addView(caption(ctx, "AD"), LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(pill(ctx, "Close  ✕", NewEraPalette.surfaceRaised, NewEraPalette.textPrimary).apply {
            contentDescription = "Close ad"
            setOnClickListener { finish(onClose) }
        }, LinearLayout.LayoutParams(-2, ctx.dp(44)))
        column.addView(bar, LinearLayout.LayoutParams(-1, -2))

        // Confirmation of the setting the user just turned on.
        val icon = TextView(ctx)
        column.addView(icon.apply {
            text = "⚡"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(NewEraPalette.success)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(NewEraPalette.surfaceRaised) }
        }, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)).apply { topMargin = ctx.dp(24); gravity = Gravity.CENTER_HORIZONTAL })
        val titleView = TextView(ctx)
        column.addView(titleView.apply {
            text = title
            textSize = 20f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(NewEraPalette.textPrimary)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(12) })
        val subtitleView = TextView(ctx)
        column.addView(subtitleView.apply {
            text = subtitle
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(NewEraPalette.textSecondary)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(4) })

        // The sponsor, in a card like the rest of the app.
        val card = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                setColor(NewEraPalette.surface)
                cornerRadius = ctx.dp(16).toFloat()
                setStroke(ctx.dp(1), NewEraPalette.outline)
            }
            setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
            alpha = 0f
        }
        var filled = false
        val handler = Handler(Looper.getMainLooper())
        val primaryButton = pill(ctx, primary, NewEraPalette.accent, NewEraPalette.onAccent).apply {
            // The reward needs the sponsor on screen for a few seconds; Close is never held back.
            isEnabled = false
            alpha = 0.5f
            text = "$primary · $primaryAfterSeconds"
            // Granting keeps the sponsor on screen: the page turns into a confirmation with a Done button,
            // and the user leaves when they choose.
            var granted = false
            setOnClickListener {
                if (granted) { dismiss(); return@setOnClickListener }
                granted = true
                onPrimary()
                outcome = {}
                icon.text = "✓"
                titleView.text = doneTitle
                subtitleView.text = doneSubtitle
                text = "Done"
            }
        }
        val web = AdWeb.create(ctx, baseUrl, frameOnly = true) {
            filled = true
            card.animate().alpha(1f).setDuration(220).start()
            onFilled()
            for (left in primaryAfterSeconds downTo 0) handler.postDelayed({
                if (left > 0) primaryButton.text = "$primary · $left"
                else { primaryButton.text = primary; primaryButton.isEnabled = true; primaryButton.alpha = 1f }
            }, (primaryAfterSeconds - left) * 1_000L)
        }
        card.addView(web, FrameLayout.LayoutParams(-1, -1))
        column.addView(FrameLayout(ctx).apply {
            addView(card, FrameLayout.LayoutParams(-1, ctx.dp(282), Gravity.CENTER))
        }, LinearLayout.LayoutParams(-1, 0, 1f))

        column.addView(primaryButton, LinearLayout.LayoutParams(-1, ctx.dp(52)))

        val d = Dialog(ctx, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen).apply {
            setContentView(column)
            setCancelable(true)
            // Back, or anything else that closes the screen, counts as Close.
            setOnDismissListener {
                handler.removeCallbacksAndMessages(null)
                web.destroy()
                dialog = null
                (outcome ?: onClose)()
            }
        }
        dialog = d
        d.show()
        AdWeb.load(web, unit, baseUrl, centered = true)
        handler.postDelayed({
            if (!filled && dialog === d) { AppLog.i("ads: full-screen ad did not fill, closed", ui = false); finish(onNoFill) }
        }, 8_000)
    }

    private fun caption(ctx: Context, value: String) = TextView(ctx).apply {
        text = value
        textSize = 12f
        letterSpacing = 0.08f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(NewEraPalette.textSecondary)
    }

    private fun pill(ctx: Context, label: String, fill: Int, textColor: Int) = Button(ctx).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setTextColor(textColor)
        stateListAnimator = null
        backgroundTintList = null
        setPadding(ctx.dp(18), 0, ctx.dp(18), 0)
        background = GradientDrawable().apply { cornerRadius = ctx.dp(22).toFloat(); setColor(fill) }
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }
}
