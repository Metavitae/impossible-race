package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Context
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.metavitae.impossiblerace.engine.Race
import com.metavitae.impossiblerace.engine.Track
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The race picture. Two modes:
 *  - AR: the camera picture from Google AR, the board set by two taps on the table (one anchor holds the whole track).
 *  - Space: no camera, the track floats in space and you turn the view with a finger (phones without Google AR).
 * The race rules are stepped here, on the drawing thread, once per frame.
 */
class RaceView(private val act: Activity, val ar: Boolean, val track: Track) : GLSurfaceView(act), GLSurfaceView.Renderer {
    enum class Phase { SEARCHING, CORNER_A, CORNER_B, PLACED }

    @Volatile var phase = if (ar) Phase.SEARCHING else Phase.PLACED
    @Volatile var trackingLost = false
    @Volatile var lastMessage: String? = null
    var race: Race? = null           // set by the activity; only touched on this thread while racing
    @Volatile var running = false     // after the countdown
    val input = Race.Input()
    // taps from the floating screen, each used once on the next frame
    @Volatile var tapUp = false; @Volatile var tapDown = false
    @Volatile var tapLeft = false; @Volatile var tapRight = false; @Volatile var tapUse = false
    /** A steering tap by screen side: -1 = left half, +1 = right half (turned into the ship's own left or right). */
    @Volatile var steerScreen = 0
    /** Frames per second, measured over the last second. */
    @Volatile var fps = 0f
    private var fpsFrames = 0; private var fpsT0 = 0L
    @Volatile var trianglesLastFrame = 0
    var autopilot = false
    var onEvents: ((List<Race.Event>) -> Unit)? = null
    var onFrame: (() -> Unit)? = null
    @Volatile var boardSizeM = 0f
    /** Where the + in the middle of the screen lands (world x, y, z), or null. */
    @Volatile var aim: FloatArray? = null
    @Volatile var aimOnSurface = false
    /** Board size while aiming at the second corner (metres a side). */
    @Volatile var previewSizeM = 0f
    /** After 8 s without a found surface, the board can still be placed where the + points. */
    @Volatile var instantAllowed = false
    /** True when the camera picture is nearly black (phone lying on its back, or covered). */
    @Volatile var cameraDark = false
    @Volatile var setCornerRequest = false
    private var searchT0 = 0f
    private var aimResult: com.google.ar.core.HitResult? = null
    @Volatile var frames = 0L

    private var session: Session? = null
    private val scene = Scene(track)
    private val taps = ConcurrentLinkedQueue<FloatArray>()
    private var anchor: Anchor? = null
    private var phi = 0f; private var scale = 1f
    private var placedAt = 0f
    private var tex = 0; private var bgProg = 0
    private val quad: FloatBuffer = buf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val uv: FloatBuffer = buf(FloatArray(8))
    private val view = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16); private val model = FloatArray(16)
    private var w = 1; private var h = 1
    private var t0 = System.nanoTime(); private var last = System.nanoTime()
    // space view
    /** First-person view from the ship's nose (true) or the table view (false). */
    @Volatile var pov = false
    private val look = floatArrayOf(1f, 0f, 0f); private var lookInit = false
    @Volatile var yaw = 35f; @Volatile var pitch = 52f; @Volatile var zoom = 1.0f

    init {
        preserveEGLContextOnPause = true
        setEGLContextClientVersion(2)
        setRenderer(this)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun resumeAr() {
        if (ar) {
            if (session == null) {
                session = Session(act).also { s ->
                    val cfg = Config(s)
                    cfg.focusMode = Config.FocusMode.AUTO
                    cfg.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                    cfg.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    cfg.lightEstimationMode = Config.LightEstimationMode.DISABLED
                    cfg.instantPlacementMode = Config.InstantPlacementMode.LOCAL_Y_UP
                    s.configure(cfg)
                }
            }
            session?.resume()
        }
        onResume()
    }

    fun pauseAr() { onPause(); session?.pause() }
    fun closeAr() { session?.close(); session = null }

    /** A tap on the screen while setting the board. */
    fun tap(x: Float, y: Float) { if (ar && phase != Phase.PLACED) taps.add(floatArrayOf(x, y)) }

    /** Start the board setting again (AR) or reset the view (space). */
    fun resetBoard() {
        if (ar) { phase = Phase.SEARCHING; aim = null; queueEvent { anchor?.detach(); anchor = null; phase = Phase.SEARCHING; searchT0 = elapsed; instantAllowed = false; previewSizeM = 0f } }
        else { yaw = 35f; pitch = 52f; zoom = 1f }
    }

    val elapsed: Float get() = (System.nanoTime() - t0) / 1e9f

    override fun onSurfaceCreated(gl: GL10?, c: EGLConfig?) {
        GLES20.glClearColor(0.01f, 0.01f, 0.04f, 1f)
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); tex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        bgProg = Gl.program(
            "attribute vec2 p; attribute vec2 t; varying vec2 v; void main(){ v=t; gl_Position=vec4(p,0.0,1.0); }",
            "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 v; uniform samplerExternalOES s; void main(){ gl_FragColor=vec4(texture2D(s,v).rgb*0.85,1.0); }")
        scene.init()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        w = width; h = height
        GLES20.glViewport(0, 0, width, height)
        @Suppress("DEPRECATION")
        session?.setDisplayGeometry(act.windowManager.defaultDisplay.rotation, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val now = System.nanoTime(); val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f); last = now
        val t = elapsed
        frames++; fpsFrames++
        if (fpsT0 == 0L) fpsT0 = now
        if (now - fpsT0 >= 1_000_000_000L) { fps = fpsFrames * 1e9f / (now - fpsT0); fpsFrames = 0; fpsT0 = now }
        val inPov = pov && phase == Phase.PLACED && race != null
        val arOk = if (ar) arFrame(drawCamera = !inPov) else true
        if (inPov) {
            // first person: the race goes on even if the camera loses the table for a moment
            stepRace(dt, ignoreTracking = true)
            povCamera(race!!, t, dt)
            Matrix.setIdentityM(model, 0)
            scene.draw(model, view, vp, race, t, 1f, hidePlayer = true)
            trianglesLastFrame = scene.trianglesDrawn
            onFrame?.invoke()
            return
        }
        if (ar && !arOk) return
        if (!ar) spaceCamera()

        when (phase) {
            Phase.PLACED -> {
                boardModel()
                stepRace(dt)
                val rise = if (ar) ((t - placedAt) / 1.2f).coerceIn(0f, 1f) else 1f
                scene.draw(model, view, vp, race, t, ease(rise))
                trianglesLastFrame = scene.trianglesDrawn
            }
            Phase.CORNER_A, Phase.CORNER_B -> {
                GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
                anchor?.takeIf { phase == Phase.CORNER_B }?.let { a ->
                    Matrix.setIdentityM(model, 0); val p = a.pose; Matrix.translateM(model, 0, p.tx(), p.ty(), p.tz())
                    scene.drawMarker(model, view, vp, t, Palette.player)
                }
                aim?.let { p ->
                    Matrix.setIdentityM(model, 0); Matrix.translateM(model, 0, p[0], p[1], p[2])
                    scene.drawReticle(model, view, vp, t, if (aimOnSurface) floatArrayOf(0.3f, 1f, 0.5f) else floatArrayOf(0.8f, 0.8f, 0.8f))
                }
            }
            else -> Unit
        }
        onFrame?.invoke()
    }

    private fun ease(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)

    private fun stepRace(dt: Float, ignoreTracking: Boolean = false) {
        val r = race ?: return
        if (!running || (ar && trackingLost && !ignoreTracking)) return
        if (autopilot) r.autopilot(input) else input.clear()
        if (tapUp) { input.up = true; tapUp = false }
        if (tapDown) { input.down = true; tapDown = false }
        if (tapLeft) { input.left = true; tapLeft = false }
        if (tapRight) { input.right = true; tapRight = false }
        if (tapUse) { input.use = true; tapUse = false }
        if (steerScreen != 0) {
            // the ship's own left, as seen on the screen right now
            val q = track.pose(r.s, r.off)
            val th = q[3]
            val leftOnScreenIsLeft = screenX(q[0] - sin(th) * 0.05f, q[1], q[2] + cos(th) * 0.05f) < screenX(q[0], q[1], q[2])
            val wantScreenLeft = steerScreen < 0
            if (wantScreenLeft == leftOnScreenIsLeft) input.left = true else input.right = true
            steerScreen = 0
        }
        r.step(dt, input)
        if (r.events.isNotEmpty()) { val ev = ArrayList(r.events); r.events.clear(); onEvents?.invoke(ev) }
    }

    private val pv = FloatArray(4); private val pw = FloatArray(4); private val mvpTmp = FloatArray(16)
    /** Where a board point lands across the screen (-1 left edge .. +1 right edge). */
    private fun screenX(x: Float, y: Float, z: Float): Float {
        Matrix.multiplyMM(mvpTmp, 0, vp, 0, model, 0)
        pv[0] = x; pv[1] = y; pv[2] = z; pv[3] = 1f
        Matrix.multiplyMV(pw, 0, mvpTmp, 0, pv, 0)
        return if (pw[3] != 0f) pw[0] / pw[3] else pw[0]
    }

    /** One AR frame: camera picture, tracking, taps. Returns false when nothing more can be drawn. */
    private fun arFrame(drawCamera: Boolean = true): Boolean {
        val s = session ?: return false
        try {
            s.setCameraTextureName(tex)
            val frame = s.update()
            if (frame.hasDisplayGeometryChanged()) {
                quad.position(0); uv.position(0)
                frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quad, Coordinates2d.TEXTURE_NORMALIZED, uv)
            }
            if (frame.timestamp != 0L && drawCamera) drawBackground()
            if (frames % 30L == 0L) checkDark(frame)
            val cam = frame.camera
            trackingLost = cam.trackingState != TrackingState.TRACKING
            if (trackingLost) return false
            cam.getViewMatrix(view, 0)
            cam.getProjectionMatrix(proj, 0, 0.03f, 50f)
            Matrix.multiplyMM(vp, 0, proj, 0, view, 0)

            if (phase == Phase.SEARCHING) {
                if (searchT0 == 0f) searchT0 = elapsed
                val found = s.getAllTrackables(Plane::class.java).any { it.trackingState == TrackingState.TRACKING && it.type == Plane.Type.HORIZONTAL_UPWARD_FACING }
                if (found) phase = Phase.CORNER_A
                else if (elapsed - searchT0 > 8f) { instantAllowed = true; phase = Phase.CORNER_A }
            }
            if (phase == Phase.CORNER_A || phase == Phase.CORNER_B) {
                // the + in the middle of the screen: a found table first, otherwise (after 8 s) a guess 0.7 m ahead
                val cx = w / 2f; val cy = h / 2f
                var hr = frame.hitTest(cx, cy).firstOrNull { r -> val tr = r.trackable; tr is Plane && tr.isPoseInPolygon(r.hitPose) && tr.type == Plane.Type.HORIZONTAL_UPWARD_FACING }
                aimOnSurface = hr != null
                if (hr == null && instantAllowed) hr = frame.hitTestInstantPlacement(cx, cy, 0.7f).firstOrNull()
                aimResult = hr
                aim = hr?.hitPose?.let { floatArrayOf(it.tx(), it.ty(), it.tz()) }
                val a0 = anchor
                if (phase == Phase.CORNER_B && a0 != null && aim != null) {
                    val dx = aim!![0] - a0.pose.tx(); val dz = aim!![2] - a0.pose.tz()
                    previewSizeM = sqrt(dx * dx + dz * dz) / 1.41421356f
                }
                if (setCornerRequest) { setCornerRequest = false; hr?.let { placeCorner(it) } ?: run { lastMessage = "The + is not on a surface yet. Aim at the table and move slowly." } }
            }
            while (true) {
                val tp = taps.poll() ?: break
                if (phase != Phase.CORNER_A && phase != Phase.CORNER_B) continue
                val hit = frame.hitTest(tp[0], tp[1]).firstOrNull { hr ->
                    val tr = hr.trackable
                    tr is Plane && tr.isPoseInPolygon(hr.hitPose) && tr.type == Plane.Type.HORIZONTAL_UPWARD_FACING
                }
                if (hit == null) { lastMessage = "That spot isn't on the table yet. Move the phone slowly and tap again."; continue }
                placeCorner(hit)
            }
        } catch (e: Throwable) { return false }
        return true
    }

    /** Corner 1 then corner 2 (from the SET CORNER button or a tap). */
    private fun placeCorner(hit: com.google.ar.core.HitResult) {
        if (phase == Phase.CORNER_A) {
            anchor?.detach(); anchor = hit.createAnchor(); phase = Phase.CORNER_B; lastMessage = null; previewSizeM = 0f
        } else if (phase == Phase.CORNER_B) {
            val a = anchor!!.pose; val b = hit.hitPose
            val dx = b.tx() - a.tx(); val dz = b.tz() - a.tz(); val d = sqrt(dx * dx + dz * dz)
            if (d < MIN_DIAG_M) { lastMessage = "Too close to corner 1. Aim at the far corner, at least 30 cm away."; return }
            if (d > MAX_DIAG_M) { lastMessage = "Too far for one board. Pick a corner within 2.5 m."; return }
            // square board with diagonal A to B: corner A at (0,0), B at (1,1)
            scale = d / 1.41421356f
            val psi = atan2(-dz / d, dx / d)
            phi = Math.toDegrees(psi.toDouble()).toFloat() + 45f
            boardSizeM = scale
            placedAt = elapsed; phase = Phase.PLACED; lastMessage = null
        }
    }

    /** A rough look at the camera picture: nearly black means the camera sees nothing. */
    private fun checkDark(frame: com.google.ar.core.Frame) {
        try {
            frame.acquireCameraImage().use { img ->
                val y = img.planes[0]; val buf = y.buffer; val rs = y.rowStride
                var sum = 0L; var n = 0
                var row = img.height / 4
                while (row < img.height * 3 / 4) { var col = img.width / 4; while (col < img.width * 3 / 4) { sum += (buf.get(row * rs + col).toInt() and 0xFF); n++; col += 16 }; row += 16 }
                cameraDark = n > 0 && sum / n < 18
            }
        } catch (e: Throwable) { /* image not ready this frame */ }
    }

    private fun boardModel() {
        Matrix.setIdentityM(model, 0)
        if (ar) {
            val p = anchor?.pose ?: return
            Matrix.translateM(model, 0, p.tx(), p.ty(), p.tz())
            Matrix.rotateM(model, 0, phi, 0f, 1f, 0f)
            Matrix.scaleM(model, 0, scale, scale, scale)
        }
    }

    /** First person: the eye sits just above the ship's nose and looks where the ship is going (smoothed). */
    private fun povCamera(r: Race, t: Float, dt: Float) {
        val q = track.pose(r.s, r.off); val th = q[3]
        var dx = kotlin.math.cos(th); var dy = q[4].coerceIn(-1f, 1f) * 0.8f; var dz = kotlin.math.sin(th)
        if (r.spinT > 0) { val sway = kotlin.math.sin(t * 14f) * 0.6f * (r.spinT / 1f); val c = kotlin.math.cos(sway); val sn = kotlin.math.sin(sway); val nx = dx * c - dz * sn; dz = dx * sn + dz * c; dx = nx }
        if (!lookInit) { look[0] = dx; look[1] = dy; look[2] = dz; lookInit = true }
        val k = (dt * 9f).coerceAtMost(1f)
        look[0] += (dx - look[0]) * k; look[1] += (dy - look[1]) * k; look[2] += (dz - look[2]) * k
        val ex = q[0] - kotlin.math.cos(th) * 0.02f; val ey = q[1] + 0.045f; val ez = q[2] - kotlin.math.sin(th) * 0.02f
        // lean into a lane change
        val lean = ((r.off - Track.laneOffset(r.lane)) * 12f).coerceIn(-0.35f, 0.35f)
        val ux = -kotlin.math.sin(th) * lean; val uz = kotlin.math.cos(th) * lean
        Matrix.setLookAtM(view, 0, ex, ey, ez, ex + look[0], ey + look[1] - 0.30f, ez + look[2], ux, 1f, uz)
        val fov = if (r.warpT > 0) 92f else 72f
        Matrix.perspectiveM(proj, 0, fov, w / h.toFloat(), 0.002f, 40f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        scene.drawStars(vp)
    }

    private fun spaceCamera() {
        val aspect = w / h.toFloat()
        Matrix.perspectiveM(proj, 0, 48f, aspect, 0.02f, 40f)
        val r = 1.35f * zoom; val py = Math.toRadians(pitch.toDouble()); val yw = Math.toRadians(yaw.toDouble())
        val ex = 0.5f + (r * cos(py) * sin(yw)).toFloat(); val ey = (r * sin(py)).toFloat(); val ez = 0.5f + (r * cos(py) * cos(yw)).toFloat()
        Matrix.setLookAtM(view, 0, ex, ey, ez, 0.5f, 0.12f, 0.5f, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        scene.drawStars(vp)
    }

    private fun drawBackground() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(bgProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        val pa = GLES20.glGetAttribLocation(bgProg, "p"); val ta = GLES20.glGetAttribLocation(bgProg, "t")
        quad.position(0); uv.position(0)
        GLES20.glVertexAttribPointer(pa, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glVertexAttribPointer(ta, 2, GLES20.GL_FLOAT, false, 0, uv)
        GLES20.glEnableVertexAttribArray(pa); GLES20.glEnableVertexAttribArray(ta)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(pa); GLES20.glDisableVertexAttribArray(ta)
    }

    private fun buf(a: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

    companion object {
        const val MIN_DIAG_M = 0.30f
        const val MAX_DIAG_M = 2.5f

        fun arAvailable(ctx: Context): Boolean = try {
            var a = ArCoreApk.getInstance().checkAvailability(ctx)
            var tries = 0
            while (a.isTransient && tries < 4) { Thread.sleep(120); a = ArCoreApk.getInstance().checkAvailability(ctx); tries++ }
            a == ArCoreApk.Availability.SUPPORTED_INSTALLED
        } catch (e: Throwable) { false }
    }
}
