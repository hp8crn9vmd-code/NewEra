package com.headswap.desk.aa

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Surface -> OpenGL -> Surface: the AA decoder draws into a SurfaceTexture, the GL thread copies the frame to the
 * encoder's input Surface (a GPU copy, no ByteBuffer) and itself redraws the last frame if there are no new ones for
 * idleRedrawMs. Needed because Android's built-in KEY_REPEAT_PREVIOUS_FRAME_AFTER repeats a frame only ~10 times
 * (kRepeatLastFrameCount) and goes quiet: on a static AA screen the HU would be left without frames after a second.
 */
class GlRelay(
    private val outSurface: Surface,
    private val width: Int,
    private val height: Int,
    private val idleRedrawMs: Long = 100,
    private val log: (String) -> Unit = {},
    /** Source AA frame size (by default same as output) and the rectangle cut from it. */
    private val srcWidth: Int = width,
    private val srcHeight: Int = height,
    crop: VideoCrop = VideoCrop.NONE,
    /** Target output rate: the gate does not pass frames to the encoder more often (0 = unlimited). */
    targetFps: Int = 0,
    limitHighFps: Boolean = false,
    preserveSourceTimestamps: Boolean = false,
    /** Draw the latest picture on an even grid of the target rate instead of when it comes ([CarSettings.steadyPace]). */
    private val steady: Boolean = false,
) {
    private val steadyClock = SteadyClock()
    private var gridNs = 0L
    private val gate = FrameGate(targetFps, limitHighFps)
    private val sourceClock = if (preserveSourceTimestamps) SurfaceFrameClock() else null
    private val thread = HandlerThread("aa-gl-relay", android.os.Process.THREAD_PRIORITY_DISPLAY)
    private lateinit var handler: Handler
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var texId = 0
    private var program = 0
    private var st: SurfaceTexture? = null
    private var aPos = 0
    private var aTex = 0
    private var uMatrix = 0
    private val tm = FloatArray(16)
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        // x, y, u, v; crop = a central rectangle instead of the whole texture (the shader applies uSTMatrix on top)
        put(floatArrayOf(
            -1f, -1f, crop.u0, crop.v0, 1f, -1f, crop.u1, crop.v0,
            -1f, 1f, crop.u0, crop.v1, 1f, 1f, crop.u1, crop.v1,
        ))
        position(0)
    }
    @Volatile private var haveFrame = false

    // placeholder -> AA transition (zoom dissolve), GL thread only
    private var introProgram = 0
    private var iPos = 0
    private var iTex = 0
    private var iMatrix = 0
    private var iT = 0
    private var iBanner = 0
    private var iVideo = 0
    private var bannerTex = 0
    private var introArmed = false
    /** Time of the first transition frame (0 = not drawn yet). */
    private var introStartNs = 0L

    /**
     * The gate skipped the last frame in the texture and it is not shown yet: tick passes it as soon as the gate opens.
     * GL thread only.
     */
    private var skipped = false
    private var lastFreshNs = 0L
    @Volatile private var released = false
    private var lastDrawNs = 0L
    @Volatile private var initError: Throwable? = null

    /** The decoder outputs frames here. */
    lateinit var inputSurface: Surface
        private set

    val fresh = AtomicLong()
    val redraws = AtomicLong()

    /**
     * How many fresh AA frames the gate did not let into the encoder right away (shown later by a redraw or replaced by
     * the next one).
     */
    val gated = AtomicLong()

    val targetFps: Int get() = gate.targetFps
    val sourceTimeFallbacks: Long get() = sourceClock?.fallbacks ?: 0
    val sourceTimeRejected: Long get() = sourceClock?.rejected ?: 0
    val sourceTimeClamps: Long get() = sourceClock?.monotonicClamps ?: 0

    /** Target rate on the fly, without recreating the codec. Any thread. */
    fun setTargetFps(fps: Int) {
        gate.targetFps = fps
    }

    fun start() {
        thread.start()
        handler = Handler(thread.looper)
        val latch = CountDownLatch(1)
        handler.post {
            try {
                init()
            } catch (t: Throwable) {
                initError = t
            }
            latch.countDown()
        }
        // on failure EGL and the thread are released: the EGL window holds the encoder Surface, and the fallback path
        // (decoder straight into the encoder) could not attach to it
        if (!latch.await(5, TimeUnit.SECONDS)) {
            stop()
            throw IllegalStateException("the GL thread did not start")
        }
        initError?.let {
            stop()
            throw IllegalStateException("GL initialization: ${it.message}", it)
        }
        if (steady) handler.post {
            gridNs = SystemClock.elapsedRealtimeNanos()
            pacer.run()
        }
    }

    /** The desktop delivers unevenly, sometimes with gaps of 100 ms; this gives the encoder the same rhythm all the time. */
    private val pacer = object : Runnable {
        override fun run() {
            if (released) return
            val period = gate.periodNs().takeIf { it > 0 } ?: STEADY_PERIOD_NS
            if (haveFrame) try {
                draw(steadyClock.next(System.nanoTime(), period))
            } catch (t: Throwable) {
                log("GlRelay.pacer: ${t.javaClass.simpleName}: ${t.message}")
            }
            val now = SystemClock.elapsedRealtimeNanos()
            gridNs += period
            if (gridNs < now - period) gridNs = now + period
            handler.postDelayed(this, ((gridNs - now) / 1_000_000).coerceAtLeast(0))
        }
    }

    private val schedule = RelaySchedule(idleRedrawMs * 1_000_000)
    /** When [tick] comes next, in elapsedRealtimeNanos; NEVER while nothing waits. GL thread only. */
    private var tickAt = NEVER

    /**
     * Looks at the picture while no new one comes: the transition is drawn every gate period, a picture the gate held
     * back is passed on when the gate opens (while the stream flows a fresh one replaces it, so the rate stays even),
     * and a still one is repeated every idleRedrawMs.
     */
    private val tick = Runnable {
        tickAt = NEVER
        if (released || !haveFrame) return@Runnable
        val due = schedule.due(SystemClock.elapsedRealtimeNanos(), introArmed, skipped, lastDrawNs, lastFreshNs, gate.periodNs())
        if (due != null && drawGated()) redraws.incrementAndGet()
        lookAgain()
    }

    /** Sets [tick] to the next moment something can be due. A later one that is already set comes first and sets it again. */
    private fun lookAgain() {
        if (steady || released || !haveFrame) return
        val now = SystemClock.elapsedRealtimeNanos()
        val wait = schedule.waitMs(now, introArmed, skipped, lastDrawNs, lastFreshNs, gate.periodNs())
        val at = now + wait * 1_000_000
        if (tickAt != NEVER) {
            if (tickAt <= at) return
            handler.removeCallbacks(tick)
        }
        tickAt = at
        handler.postDelayed(tick, wait)
    }

    /**
     * Transition from the placeholder frame to AA: the first frame after the call = the whole placeholder, then over
     * INTRO_MS it grows and fades, while AA under it "pulls back" from a slight zoom into place. The Bitmap is released
     * after upload to GL.
     */
    fun startIntro(banner: Bitmap) {
        if (released) return
        handler.post {
            try {
                if (!released) {
                    uploadIntro(banner)
                    lookAgain()
                }
            } catch (t: Throwable) {
                introArmed = false
                log("GlRelay.startIntro: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                banner.recycle()
            }
        }
    }

    private fun uploadIntro(banner: Bitmap) {
        if (introProgram == 0) {
            introProgram = buildProgram(INTRO_VERTEX, INTRO_FRAGMENT)
            iPos = GLES20.glGetAttribLocation(introProgram, "aPosition")
            iTex = GLES20.glGetAttribLocation(introProgram, "aTextureCoord")
            iMatrix = GLES20.glGetUniformLocation(introProgram, "uSTMatrix")
            iT = GLES20.glGetUniformLocation(introProgram, "uT")
            iBanner = GLES20.glGetUniformLocation(introProgram, "sBanner")
            iVideo = GLES20.glGetUniformLocation(introProgram, "sTexture")
            val t = IntArray(1)
            GLES20.glGenTextures(1, t, 0)
            bannerTex = t[0]
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bannerTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, banner, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        introArmed = true
        introStartNs = 0
        log("GlRelay: the placeholder -> AA transition is armed (${banner.width}x${banner.height})")
    }

    /** The placeholder is as large as the picture (8 MB at 1080p) and would stay in graphics memory for the whole drive. */
    private fun releaseIntro() {
        introArmed = false
        GLES20.glDeleteTextures(1, intArrayOf(bannerTex), 0)
        GLES20.glDeleteProgram(introProgram)
        bannerTex = 0
        introProgram = 0
    }

    /** New AA session: do not repeat the old frame until the first new one. */
    fun clear() {
        haveFrame = false
    }

    /**
     * A frame goes to the encoder only if the gate lets it; otherwise it stays in the texture (updateTexImage already
     * done) until the next redraw.
     */
    private fun drawGated(fresh: Boolean = false): Boolean {
        if (!gate.shouldEmit(SystemClock.elapsedRealtimeNanos())) {
            skipped = true
            if (fresh) gated.incrementAndGet()      // repeated tick refusals of the same frame are not counted
            return false
        }
        val sourcePts = sourceClock?.presentationNs(System.nanoTime())
        if (sourceClock != null && sourcePts == null) return false
        skipped = false
        draw(sourcePts)
        return true
    }

    fun stop() {
        if (released) return
        released = true
        val latch = CountDownLatch(1)
        handler.post {
            try {
                handler.removeCallbacks(tick)
                handler.removeCallbacks(pacer)
                st?.release()
                // init() may have failed before inputSurface: without the check the exception would skip the EGL
                // release below
                if (::inputSurface.isInitialized) inputSurface.release()
                if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
                    if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                    EGL14.eglTerminate(display)
                }
            } catch (t: Throwable) {
                log("GlRelay.stop: ${t.message}")
            }
            latch.countDown()
        }
        latch.await(2, TimeUnit.SECONDS)
        thread.quitSafely()
    }

    private fun init() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        check(EGL14.eglInitialize(display, ver, 0, ver, 1)) { "eglInitialize" }
        val cfgAttrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
        )
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        check(EGL14.eglChooseConfig(display, cfgAttrs, 0, cfgs, 0, 1, n, 0) && n[0] > 0) { "eglChooseConfig" }
        context = EGL14.eglCreateContext(display, cfgs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext" }
        eglSurface = EGL14.eglCreateWindowSurface(display, cfgs[0], outSurface, intArrayOf(EGL14.EGL_NONE), 0)
        check(eglSurface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface" }
        check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "eglMakeCurrent" }

        program = buildProgram(VERTEX, FRAGMENT)
        aPos = GLES20.glGetAttribLocation(program, "aPosition")
        aTex = GLES20.glGetAttribLocation(program, "aTextureCoord")
        uMatrix = GLES20.glGetUniformLocation(program, "uSTMatrix")
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        texId = tex[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val s = SurfaceTexture(texId)
        s.setDefaultBufferSize(srcWidth, srcHeight)
        s.setOnFrameAvailableListener({ onFrame() }, handler)
        st = s
        inputSurface = Surface(s)
        android.opengl.Matrix.setIdentityM(tm, 0)
    }

    private fun onFrame() {
        if (released) return
        try {
            val texture = st ?: return
            texture.updateTexImage()
            texture.getTransformMatrix(tm)
            sourceClock?.let { clock ->
                val hadFallback = clock.fallbacks > 0
                when (clock.latch(texture.timestamp, System.nanoTime())) {
                    SurfaceFrameClock.Latch.REJECTED -> { haveFrame = false; return }
                    SurfaceFrameClock.Latch.SAME_BUFFER -> { haveFrame = true; lookAgain(); return }
                    SurfaceFrameClock.Latch.FRESH -> Unit
                }
                if (!hadFallback && clock.fallbacks > 0) log("GlRelay: native source timestamp unavailable; using arrival-time fallback")
            }
            haveFrame = true
            fresh.incrementAndGet()
            lastFreshNs = SystemClock.elapsedRealtimeNanos()
            if (!steady) drawGated(fresh = true)
            lookAgain()
        } catch (t: Throwable) {
            log("GlRelay.onFrame: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /**
     * How many pictures the source made so far, and the brightest spot of the last one, 0..255; -1 when there is none.
     * For the question whether the car still shows something. Answers on the GL thread, or at once when it has ended.
     */
    fun look(answer: (frames: Long, brightest: Int) -> Unit) {
        val asked = !released && handler.post {
            val spot = if (released || !haveFrame) -1 else try { brightest() } catch (t: Throwable) {
                log("GlRelay.look: ${t.javaClass.simpleName}: ${t.message}")
                -1
            }
            answer(fresh.get(), spot)
        }
        if (!asked) answer(fresh.get(), -1)
    }

    /** Draws the picture once more, very small and beside the encoder, and reads it back. */
    private fun brightest(): Int {
        val texture = IntArray(1)
        val target = IntArray(1)
        GLES20.glGenTextures(1, texture, 0)
        GLES20.glGenFramebuffers(1, target, 0)
        try {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture[0])
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, LOOK_W, LOOK_H, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target[0])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture[0], 0)
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) return -1
            GLES20.glViewport(0, 0, LOOK_W, LOOK_H)
            GLES20.glUseProgram(program)
            GLES20.glUniformMatrix4fv(uMatrix, 1, false, tm, 0)
            paint(aPos, aTex)
            val spots = ByteBuffer.allocateDirect(LOOK_W * LOOK_H * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, LOOK_W, LOOK_H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, spots)
            if (GLES20.glGetError() != GLES20.GL_NO_ERROR) return -1
            var most = 0
            for (at in 0 until LOOK_W * LOOK_H * 4) if (at % 4 != 3) most = maxOf(most, spots.get(at).toInt() and 0xff)
            return most
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            GLES20.glDeleteFramebuffers(1, target, 0)
            GLES20.glDeleteTextures(1, texture, 0)
        }
    }

    private fun draw(sourcePts: Long?) {
        GLES20.glViewport(0, 0, width, height)
        var pos = aPos
        var texAttr = aTex
        if (introArmed) {
            val now = SystemClock.elapsedRealtimeNanos()
            if (introStartNs == 0L) introStartNs = now
            val t = (now - introStartNs) / (INTRO_MS * 1_000_000f)
            if (t >= 1f) {
                releaseIntro()
                log("GlRelay: the placeholder -> AA transition is complete")
            } else {
                GLES20.glUseProgram(introProgram)
                GLES20.glUniform1f(iT, t)
                GLES20.glUniform1i(iVideo, 0)
                GLES20.glUniform1i(iBanner, 1)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bannerTex)
                GLES20.glUniformMatrix4fv(iMatrix, 1, false, tm, 0)
                pos = iPos
                texAttr = iTex
            }
        }
        if (!introArmed) {
            GLES20.glUseProgram(program)
            GLES20.glUniformMatrix4fv(uMatrix, 1, false, tm, 0)
        }
        paint(pos, texAttr)
        lastDrawNs = SystemClock.elapsedRealtimeNanos()
        // Native input keeps the source buffer PTS, including time spent waiting for GL/FPS.
        // AA retains its existing relay-time behavior because decoder timestamps are media time.
        EGLExt.eglPresentationTimeANDROID(display, eglSurface, sourcePts ?: System.nanoTime())
        EGL14.eglSwapBuffers(display, eglSurface)
    }

    private fun paint(pos: Int, texAttr: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        quad.position(0)
        GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(pos)
        quad.position(2)
        GLES20.glVertexAttribPointer(texAttr, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(texAttr)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun buildProgram(vs: String, fs: String): Int {
        fun compile(type: Int, src: String): Int {
            val sh = GLES20.glCreateShader(type)
            GLES20.glShaderSource(sh, src)
            GLES20.glCompileShader(sh)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "shader: ${GLES20.glGetShaderInfoLog(sh)}" }
            return sh
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "linking: ${GLES20.glGetProgramInfoLog(p)}" }
        return p
    }

    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142
        private const val NEVER = Long.MAX_VALUE
        /** Fine enough to meet the words and signs of any page. */
        private const val LOOK_W = 96
        private const val LOOK_H = 54

        private const val STEADY_PERIOD_NS = 1_000_000_000L / 30

        /**
         * Duration of the placeholder -> AA transition. Longer - at low CBR bitrate the dissolve breaks into blocks.
         */
        private const val INTRO_MS = 700L

        // uT 0..1, e = ease-out cubic. AA: zoom 1.08 -> 1 (crop coordinates shrink toward the center before uSTMatrix).
        // Placeholder: zoom 1 -> 1.35 and opacity 1 -> 0 (slightly faster than the zoom, so it does not hang as a haze
        // at the end). uT is shared by both shaders: the precision must match (GLSL ES), the vertex default is highp,
        // the fragment one mediump - Mali (Exynos 9611) fails at link time on this, Adreno forgives. Explicit mediump
        // in both.
        private const val INTRO_VERTEX = """
            uniform mat4 uSTMatrix;
            uniform mediump float uT;
            attribute vec4 aPosition;
            attribute vec4 aTextureCoord;
            varying vec2 vTextureCoord;
            varying vec2 vScreen;
            void main() {
                gl_Position = aPosition;
                float e = 1.0 - pow(1.0 - uT, 3.0);
                float z = mix(1.08, 1.0, e);
                vec2 c = vec2(0.5, 0.5);
                vec4 tc = vec4(c + (aTextureCoord.xy - c) / z, 0.0, 1.0);
                vTextureCoord = (uSTMatrix * tc).xy;
                vScreen = vec2(aPosition.x * 0.5 + 0.5, 0.5 - aPosition.y * 0.5);
            }
        """
        private const val INTRO_FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTextureCoord;
            varying vec2 vScreen;
            uniform samplerExternalOES sTexture;
            uniform sampler2D sBanner;
            uniform float uT;
            void main() {
                vec4 aa = texture2D(sTexture, vTextureCoord);
                float e = 1.0 - pow(1.0 - uT, 3.0);
                float s = mix(1.0, 1.35, e);
                vec4 b = texture2D(sBanner, (vScreen - 0.5) / s + 0.5);
                float a = 1.0 - smoothstep(0.0, 0.85, uT);
                gl_FragColor = vec4(mix(aa.rgb, b.rgb, a), 1.0);
            }
        """
        private const val VERTEX = """
            uniform mat4 uSTMatrix;
            attribute vec4 aPosition;
            attribute vec4 aTextureCoord;
            varying vec2 vTextureCoord;
            void main() {
                gl_Position = aPosition;
                vTextureCoord = (uSTMatrix * aTextureCoord).xy;
            }
        """
        private const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTextureCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vTextureCoord);
            }
        """
    }
}
