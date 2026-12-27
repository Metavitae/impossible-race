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
import com.metavitae.impossiblerace.engine.Tutorial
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
 *  - AR: the camera picture from Google AR, the board set by two taps on the table (Hold keeps the whole track on its spot).
 *  - Space: no camera, the track floats in space and you turn the view with a finger (phones without Google AR).
 * The race rules are stepped here, on the drawing thread, once per frame.
 */
class RaceView(private val act: Activity, val ar: Boolean, val track: Track) : GLSurfaceView(act), GLSurfaceView.Renderer {
    /** SEARCHING for a surface, AIM the + where the track's middle goes, PLACED. (CORNER_B is no longer used.) */
    enum class Phase { SEARCHING, CORNER_A, CORNER_B, PLACED }
    /** TABLE = the whole track from where you stand; CHASE = just behind your ship; POV = from the ship's nose. */
    enum class Cam { TABLE, CHASE, POV }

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
    /** 1 = normal; lower = slow motion (the first Moon pass ever slows the race to explain it). */
    @Volatile var slowMo = 1f
    /** Spectating (the player is out or just watching): which rival the camera follows, -1 = whoever leads. */
    @Volatile var spectate = -1
    /** The ship the cameras follow: the player, or (when out) the chosen rival. {s, off, drop, spin} */
    private fun follow(r: Race): FloatArray {
        if (!r.out || r.rivals.isEmpty()) return floatArrayOf(r.s, r.off, r.low(), r.spinT)
        val rv = spectated(r) ?: return floatArrayOf(r.s, r.off, r.low(), r.spinT)
        return floatArrayOf(rv.s, rv.off, rv.low(track), rv.spinT)
    }
    fun spectated(r: Race): com.metavitae.impossiblerace.engine.Rival? {
        if (spectate in r.rivals.indices && !r.rivals[spectate].out) return r.rivals[spectate]
        return r.order().firstOrNull { it != null && !it.out }
    }
    /** Switch the spectator camera to the next ship still racing; returns its name. */
    fun nextSpectate(r: Race): String {
        val n = r.rivals.size; if (n == 0) return ""
        val cur = r.rivals.indexOf(spectated(r))
        for (k in 1..n) { val i = (cur + k) % n; if (!r.rivals[i].out) { spectate = i; return r.rivals[i].name } }
        return ""
    }
    /** Frames per second, measured over the last second. */
    @Volatile var fps = 0f
    private var fpsFrames = 0; private var fpsT0 = 0L
    @Volatile var trianglesLastFrame = 0
    var autopilot = false
    /** The guided lap's lessons (null in a normal race): they slow the race down and wait for the player. */
    var tutorial: Tutorial? = null
    var onEvents: ((List<Race.Event>) -> Unit)? = null
    var onFrame: (() -> Unit)? = null
    /** Right after a frame is drawn, on the GL thread, with the screen size (Nightlife's TVs read the picture here). */
    var afterFrame: ((Int, Int) -> Unit)? = null
    @Volatile var boardSizeM = 0f
    /** The track's longest side in metres (from the size slider). */
    @Volatile var sizeM = 1f
    /** Where the camera looks along the floor (world x, z), for turning the track to face away from you. */
    private var camFx = 0f; private var camFz = -1f
    /** Where the + in the middle of the screen lands (world x, y, z), or null. */
    @Volatile var aim: FloatArray? = null
    @Volatile var aimOnSurface = false
    /** Board size while aiming at the second corner (metres a side). */
    @Volatile var previewSizeM = 0f
    /** After 8 s without a found surface, the board can still be placed where the + points. */
    @Volatile var instantAllowed = false
    /** True when the camera picture is nearly black (phone lying on its back, or covered). */
    @Volatile var cameraDark = false
    /** How bright the camera picture is (0-255, middle of the picture), measured twice a second; -1 = not yet. */
    @Volatile var cameraLuma = -1
    /** 0 = normal glow, 1 = the bright-light look (outdoors, in the sun): darker glass under the floors, stronger rails. */
    @Volatile var sunLook = false
    private var sunK = 0f
    private var lastDrawNs = 0L
    @Volatile var setCornerRequest = false
    private var searchT0 = 0f
    private var aimResult: com.google.ar.core.HitResult? = null
    @Volatile var frames = 0L

    private var session: Session? = null
    private val scene = Scene(track, act)
    /** Show the player's aiming line (only in a race they fly themselves). */
    var aimOn: Boolean get() = scene.aimOn; set(v) { scene.aimOn = v }
    /** The Sun and the planet in the sky (set before the surface is made). */
    val sky = Sky(track.sizeX, track.width)
    private val taps = ConcurrentLinkedQueue<FloatArray>()
    private val hold = Hold()
    private var phi = 0f; private var scale = 1f
    /** What happened to the track's hold on the floor, for the diary (read and emptied by the screen). */
    val holdNotes = ConcurrentLinkedQueue<String>()
    private var placedAt = 0f
    private var tex = 0; private var bgProg = 0
    private val quad: FloatBuffer = buf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val uv: FloatBuffer = buf(FloatArray(8))
    private val view = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16); private val model = FloatArray(16)
    private var w = 1; private var h = 1
    private var t0 = System.nanoTime(); private var last = System.nanoTime()
    // space view
    /** A sound in the scene this frame: which loop, how loud, left/right, pitch (speed and Doppler). */
    class AudioSrc(val key: String, val name: String, val vol: Float, val pan: Float, val rate: Float)
    var onAudio: ((List<AudioSrc>) -> Unit)? = null
    private val prevD = HashMap<String, Float>(); private var audioDt = 0f
    private val eyeBoard = FloatArray(3)
    /** The small picture-in-picture window (GL pixels, origin bottom-left: x, y, w, h); shows the other view. */
    @Volatile var pip: IntArray? = null
    @Volatile var pipOn = true
    private val arView = FloatArray(16); private val arProj = FloatArray(16)
    @Volatile var cam = Cam.TABLE
    val pov: Boolean get() = cam != Cam.TABLE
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
        if (ar) { phase = Phase.SEARCHING; aim = null; queueEvent { hold.clear(); phase = Phase.SEARCHING; searchT0 = elapsed; instantAllowed = false; previewSizeM = 0f } }
        else { yaw = 35f; pitch = 52f; zoom = 1f }
    }

    val elapsed: Float get() = (System.nanoTime() - t0) / 1e9f

    override fun onSurfaceCreated(gl: GL10?, c: EGLConfig?) {
        GLES20.glClearColor(0.035f, 0.04f, 0.12f, 1f)
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); tex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        bgProg = Gl.program(
            "attribute vec2 p; attribute vec2 t; varying vec2 v; void main(){ v=t; gl_Position=vec4(p,0.0,1.0); }",
            "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 v; uniform samplerExternalOES s; uniform float k; void main(){ gl_FragColor=vec4(texture2D(s,v).rgb*k,1.0); }")
        scene.init()
        scene.surfaces(try { act.assets.open("moon.jpg").use { android.graphics.BitmapFactory.decodeStream(it) } } catch (e: Exception) { null },
            try { act.assets.open("rock.jpg").use { android.graphics.BitmapFactory.decodeStream(it) } } catch (e: Exception) { null })
        val shipKeys = listOf("ship", "rival0", "rival1", "rival2", "rival3", "rival4")
        scene.shipBodies(shipKeys.associateWith { k -> try { act.assets.open("ships/$k.mesh").use { it.readBytes() } } catch (e: Exception) { null } },
            shipKeys.associateWith { k -> try { act.assets.open("ships/$k.txt").use { it.readBytes().decodeToString() } } catch (e: Exception) { null } },
            shipKeys.associateWith { k -> try { act.assets.open("ships/$k.webp").use { android.graphics.BitmapFactory.decodeStream(it) } } catch (e: Exception) { null } })
        scene.shipWrecks(shipKeys.associateWith { k -> try { act.assets.open("ships/$k.wreck").use { it.readBytes() } } catch (e: Exception) { null } },
            shipKeys.associateWith { k -> try { act.assets.open("ships/$k.txt").use { it.readBytes().decodeToString() } } catch (e: Exception) { null } })
        val bmp = try { sky.sun?.let { act.assets.open(it.texture()).use { st -> android.graphics.BitmapFactory.decodeStream(st) } } } catch (e: Exception) { null }
        sky.init(bmp)
        sky.sun?.let { scene.sunColor = it.color }
    }
    fun setSunColor(c: FloatArray) { scene.sunColor = c }
    /** Eclipse level for the sky and the floors, from the race's planet. */
    private fun skyState() { val r = race ?: return; val e = r.terrain.eclipseLevel(r.time); sky.eclipse = e; scene.eclipse = e }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        w = width; h = height
        GLES20.glViewport(0, 0, width, height)
        @Suppress("DEPRECATION")
        session?.setDisplayGeometry(act.windowManager.defaultDisplay.rotation, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        // Heat: the camera gives 30 new pictures a second, so the camera view is drawn 30 times a second, not 60
        // (about half the graphics work). Chase and 1st person (no camera picture) stay at the screen's full rate.
        if (ar && !(pov && phase == Phase.PLACED && race != null)) {
            val since = System.nanoTime() - lastDrawNs
            if (since in 0 until 31_000_000L) try { Thread.sleep((31_000_000L - since) / 1_000_000L) } catch (e: InterruptedException) { }
        }
        lastDrawNs = System.nanoTime()
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val now = System.nanoTime(); val dt = ((now - last) / 1e9f).coerceIn(0f, 0.1f); last = now   // a slow phone still races at the true speed
        val t = elapsed
        frames++; fpsFrames++
        if (fpsT0 == 0L) fpsT0 = now
        if (now - fpsT0 >= 1_000_000_000L) { fps = fpsFrames * 1e9f / (now - fpsT0); fpsFrames = 0; fpsT0 = now }
        val inPov = pov && phase == Phase.PLACED && race != null
        val arOk = if (ar) arFrame(drawCamera = !inPov) else true
        if (inPov) {
            // chase or first person: the race goes on even if the camera loses the table for a moment
            stepRace(dt, ignoreTracking = true)
            povCamera(race!!, t, dt, chase = cam == Cam.CHASE)
            Matrix.setIdentityM(model, 0)
            noteMainCamera()
            skyState(); sky.draw(model, view, vp, t)
            drawWorld(race, t, 1f, hidePlayer = cam == Cam.POV, pip = false, beacon = false, chase = cam == Cam.CHASE, close = true)
            speedLines(race!!, t, w / h.toFloat())
            trianglesLastFrame = scene.trianglesDrawn
            audio(race!!, dt, firstPerson = cam == Cam.POV)
            drawPip(t, dt, mainIsPov = true)
            onFrame?.invoke()
            afterFrame?.invoke(w, h)
            return
        }
        if (ar && !arOk) return
        if (!ar) spaceCamera()

        when (phase) {
            Phase.PLACED -> {
                boardModel()
                noteMainCamera()
                stepRace(dt)
                val rise = if (ar) ((t - placedAt) / 1.2f).coerceIn(0f, 1f) else 1f
                if (!ar) scene.drawGround(baseModel, view, vp)
                if (rise >= 1f) { skyState(); sky.draw(baseModel, view, vp, t) }
                drawWorld(race, t, ease(rise), hidePlayer = false, pip = false, beacon = true, chase = false, close = false)
                race?.let { drawPark(it, t) }
                trianglesLastFrame = scene.trianglesDrawn
                race?.let { r -> eyeFromView(); audio(r, dt, firstPerson = false); if (rise >= 1f) drawPip(t, dt, mainIsPov = false) }
            }
            Phase.CORNER_A, Phase.CORNER_B -> {
                GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
                aim?.let { p ->
                    val c = if (aimOnSurface) floatArrayOf(0.3f, 1f, 0.5f) else floatArrayOf(0.8f, 0.8f, 0.8f)
                    Matrix.setIdentityM(model, 0); Matrix.translateM(model, 0, p[0], p[1], p[2])
                    scene.drawReticle(model, view, vp, t, c)
                    // the outline of the track's board, the size from the slider, turned to face away from you
                    trackModel(p[0], p[1], p[2], phiFromCamera(), sizeM / track.roomLength())
                    scene.drawOutline(model, vp, c)
                }
            }
            else -> Unit
        }
        if (snapWanted) { snapWanted = false; takeSnap() }
        onFrame?.invoke()
        afterFrame?.invoke(w, h)
    }

    private fun ease(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)

    /** Watching another phone's race (the two-phone link): the race is never stepped here, only filled from the wifi. */
    @Volatile var remoteApply: ((Float) -> Unit)? = null
    /** A spectator sees the whole track (the light is for pilots). */
    @Volatile var spectating = false
    /** Racing together, the host: the friends' taps go to their ships before each step. */
    @Volatile var beforeStep: ((Race) -> Unit)? = null
    /** Racing together, a friend's phone: this phone's taps (the game's own sides) go to the host. */
    @Volatile var guestTaps: ((Race.Input) -> Unit)? = null
    private val guestIn = Race.Input()
    // ---------- the winner's celebration on the track (founder, Nov 23: "a great celebration for the winners") ----------
    /** Told once, the moment the race has a winner: -1 = this phone's own ship, i = rival ship i. (Every phone: host, friends, watchers.) */
    @Volatile var onWinner: ((Int) -> Unit)? = null
    /** True when friends race for fun (not a Grand Prix): then the first friend home is the one to celebrate. */
    @Volatile var forFun: (() -> Boolean)? = null
    private var winnerSeen = false; private var mineSeen = false; private var seenRace: Race? = null
    /** Smoke at the start, fireworks at the finish; call it on the drawing thread (queueEvent). */
    val party: Party get() = scene.party
    val driveIn: DriveIn get() = scene.driveIn
    val gate: Gate get() = scene.gate
    private fun celebrate(r: Race, dt: Float) {
        if (r !== seenRace) { seenRace = r; winnerSeen = false; mineSeen = false; scene.party.over() }   // raced again: a new party (it never came a second time)
        if (!winnerSeen && r.time > 1f) {
            val who = r.firstHome(forFun?.invoke() == true)
            if (who != -2) { winnerSeen = true; val c = if (who < 0) com.metavitae.impossiblerace.engine.Rival.colorOf(r.me) else r.rivals[who].color; scene.party.finish(c, 1f); scene.party.lap(who, c); scene.driveIn.cheer(1f, 24f); scene.gate.colour = c; scene.gate.wild = 1f; scene.gate.flags = true; onWinner?.invoke(who) }
        }
        // my own finish, when somebody else won: the show goes on for me too
        if (!mineSeen && r.finishTime >= 0f && r.time > 1f) { mineSeen = true; scene.driveIn.cheer(1f, 14f); val mine = com.metavitae.impossiblerace.engine.Rival.colorOf(r.me); val p = r.place(); scene.party.finish(mine, if (p == 1) 1f else if (p <= 3) 0.8f else 0.55f) }
    }
    private fun stepRace(dt: Float, ignoreTracking: Boolean = false) {
        val r = race ?: return
        scene.gravity = r.gravity()
        if (paused) return   // PAUSE (solo): the race stands still, the view still turns and resizes
        remoteApply?.let {
            it(dt * r.pace)
            celebrate(r, dt)
            guestTaps?.let { send ->
                val g = guestIn.clear()
                if (tapUp) { g.up = true; tapUp = false }
                if (tapDown) { g.down = true; tapDown = false }
                if (tapUse) { g.use = true; tapUse = false }
                if (steerScreen != 0) { if (steerScreen < 0 == gameLeftOnScreenLeft) g.left = true else g.right = true; steerScreen = 0 }
                if (g.up || g.down || g.left || g.right || g.use) send(g)
            }
            return
        }
        if (!running || (ar && trackingLost && !ignoreTracking)) return
        val tu = tutorial
        if (autopilot) { if (tu != null) tu.helper(r, input) else r.autopilot(input); if (r.finishTime >= 0f) input.use = false }   // no shooting on the lap of honour
        else input.clear()
        if (tapUp) { input.up = true; tapUp = false }
        if (tapDown) { input.down = true; tapDown = false }
        if (tapLeft) { input.left = true; tapLeft = false }
        if (tapRight) { input.right = true; tapRight = false }
        if (tapUse) { input.use = true; tapUse = false }
        if (steerScreen != 0) {
            // ONE rule in every view: the ship moves toward the side of the screen you tapped.
            // Measured with the main view's own camera (kept from the last drawn frame), never the small window's,
            // and never assumed: the game's "left" is not always the screen's left (in chase it is the screen's right).
            if (steerScreen < 0 == gameLeftOnScreenLeft) input.left = true else input.right = true
            checkSide = steerScreen; checkFrom = shipAcross(); checkT = 0.45f; checkHeading = r.let { track.pose(it.s, it.off)[3] }
            steerScreen = 0
        }
        beforeStep?.invoke(r)
        // the guided lap keeps the old, gentler speed while a lesson shows and flies faster in between (0.77); races run at PACE, in small steps so nothing is jumped over
        val rd = if (tu != null) dt * tu.timeScale() * (1f + 0.4f * ((tu.timeScale() - 0.45f) / 0.55f).coerceIn(0f, 1f)) * slowMo else dt * Race.PACE * slowMo
        val parts = kotlin.math.ceil(rd / 0.034f).toInt().coerceIn(1, 6)
        for (k in 0 until parts) { if (k == 1) input.clear(); r.step(rd / parts, input) }
        tu?.after(r, ArrayList(r.events), dt)
        feel(r, dt); onFeelEvents(r, r.events)
        if (r.events.isNotEmpty()) { val ev = ArrayList(r.events); r.events.clear(); onEvents?.invoke(ev) }
        celebrate(r, dt)
    }

    private val pv = FloatArray(4); private val pw = FloatArray(4); private val mvpTmp = FloatArray(16)
    /** True when the game's "left" side of the ship shows on the left of the screen in the main view right now. */
    @Volatile var gameLeftOnScreenLeft = true
    /** Call right after the main view's camera and board are set (before the small window is drawn). */
    private fun noteMainCamera() {
        val r = race ?: return
        val q = track.pose(r.s, r.off); val th = q[3]
        val a = screenX(q[0] - sin(th) * 0.05f, q[1], q[2] + cos(th) * 0.05f)
        val b = screenX(q[0] + sin(th) * 0.05f, q[1], q[2] - cos(th) * 0.05f)
        // only when the two sides are clearly apart on screen (a ship seen nose-on keeps the last answer)
        lastSideSep = a - b
        if (kotlin.math.abs(a - b) > 0.004f) gameLeftOnScreenLeft = a < b
        // the check: a short moment after a tap, did the ship really move toward the tapped side of the screen?
        if (checkSide != 0 && !checkFrom.isNaN()) {
            checkT -= 1f / 60f
            if (checkT <= 0f) {
                val moved = shipAcross() - checkFrom
                val turned = race?.let { kotlin.math.abs(track.pose(it.s, it.off)[3] - checkHeading) } ?: 0f
                // on a tight curve (a spiral) the ship turns too far in the half second: the screen can't judge it
                if (turned > 0.35f || kotlin.math.abs(lastSideSep) < 0.02f) steerSkipped++
                else if (kotlin.math.abs(moved) > 0.004f) { if ((moved < 0) == (checkSide < 0)) steerRightWay++ else { steerWrongWay++
                    val r0 = race; val q0 = if (r0 != null) track.pose(r0.s, r0.off) else null
                    steerNotes.add("$cam tap=$checkSide moved=${"%.4f".format(moved)} sep=${"%.4f".format(lastSideSep)} L=$gameLeftOnScreenLeft s=${r0?.s} lane=${r0?.lane} off=${r0?.off} heading=${q0?.get(3)} seg=${r0?.let { track.segmentAt(it.s).name }} spin=${r0?.spinT} slick=${r0?.slickT} ice=${r0?.iceT}") } }
                checkSide = 0
            }
        }
    }
    /** Taps that moved the ship toward the tapped side of the screen, and taps that moved it away (must stay 0). */
    @Volatile var steerRightWay = 0; @Volatile var steerWrongWay = 0
    private var lastSideSep = 0f; private var checkHeading = 0f
    /** Taps the screen check could not judge (the ship turned more than 20 degrees while it waited). */
    @Volatile var steerSkipped = 0
    /** Details of each wrong-way tap, for the test result. */
    val steerNotes = java.util.Collections.synchronizedList(ArrayList<String>())
    private var checkSide = 0; private var checkFrom = Float.NaN; private var checkT = 0f
    /** Where the ship sits across the screen, measured from the middle of the track under it (the camera may follow it). */
    private fun shipAcross(): Float {
        val r = race ?: return Float.NaN
        val q = track.pose(r.s, r.off); val c = track.pose(r.s, 0f)
        return screenX(q[0], q[1], q[2]) - screenX(c[0], c[1], c[2])
    }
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
            if (frames % 15L == 0L) checkDark(frame)
            // the bright-light look eases in and out over about a second
            sunK += ((if (sunLook) 1f else 0f) - sunK) * 0.05f; scene.sun = sunK
            val cam = frame.camera
            trackingLost = cam.trackingState != TrackingState.TRACKING
            if (trackingLost) return false
            cam.getViewMatrix(view, 0)
            cam.getProjectionMatrix(proj, 0, 0.03f, 80f)
            cam.displayOrientedPose.zAxis.let { z -> val l = sqrt(z[0] * z[0] + z[2] * z[2]); if (l > 0.1f) { camFx = -z[0] / l; camFz = -z[2] / l } }
            System.arraycopy(view, 0, arView, 0, 16); System.arraycopy(proj, 0, arProj, 0, 16)
            Matrix.multiplyMM(vp, 0, proj, 0, view, 0)

            if (phase == Phase.PLACED) hold.update(s)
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
                if (setCornerRequest) { setCornerRequest = false; hr?.let { placeCorner(it) } ?: run { lastMessage = tr("The + is not on a surface yet. Aim at the table and move slowly.") } }
            }
            while (true) {
                val tp = taps.poll() ?: break
                if (phase != Phase.CORNER_A && phase != Phase.CORNER_B) continue
                val hit = frame.hitTest(tp[0], tp[1]).firstOrNull { hr ->
                    val tr = hr.trackable
                    tr is Plane && tr.isPoseInPolygon(hr.hitPose) && tr.type == Plane.Type.HORIZONTAL_UPWARD_FACING
                }
                if (hit == null) { lastMessage = tr("That spot isn't on the table yet. Move the phone slowly and tap again."); continue }
                placeCorner(hit)
            }
        } catch (e: Throwable) { return false }
        return true
    }

    /** AR, two fingers (founder, Nov 12): the track on the floor or table grows or shrinks, 0.5 to 20 m, also once it is set. GL thread. */
    fun resizeAr(m: Float) {
        sizeM = m.coerceIn(TrackChoice.MIN_M, TrackChoice.MAX_M)
        if (phase == Phase.PLACED) {
            val to = sizeM / track.roomLength(); val e = eyeW()
            // it grows and shrinks round the spot you look at on the floor (or your own feet), so the track near you stays where it is
            // (from the middle, on a 30 m track, everything near slid away: founder, Dec 26)
            var px = e[0]; var pz = e[2]; val dy = hold.y - e[1]
            if (e[4] < -0.15f && dy < 0f) { val k = dy / e[4]; val far = k * sqrt(e[3] * e[3] + e[5] * e[5]); if (far < 6f) { px += e[3] * k; pz += e[5] * k } }
            // only a spot on the board: from outside it, the board's nearest edge
            val hx = track.sizeX * scale / 2f; val hz = track.width * scale / 2f; val c = cos(Math.toRadians(hold.yaw.toDouble())).toFloat(); val n = sin(Math.toRadians(hold.yaw.toDouble())).toFloat()
            val wx = px - hold.x; val wz = pz - hold.z; val bx = (wx * c - wz * n).coerceIn(-hx, hx); val bz = (wx * n + wz * c).coerceIn(-hz, hz)
            px = hold.x + bx * c + bz * n; pz = hold.z - bx * n + bz * c
            val g = to / scale; hold.moveTo(px + (hold.x - px) * g, hold.y, pz + (hold.z - pz) * g)
            scale = to; boardSizeM = sizeM
        }
    }
    private val eyeInv = FloatArray(16); private val eyeOut = FloatArray(6)
    /** The phone in the room: where it is, and which way its camera looks. */
    private fun eyeW(): FloatArray { if (Matrix.invertM(eyeInv, 0, arView, 0)) for (i in 0..2) { eyeOut[i] = eyeInv[12 + i]; eyeOut[3 + i] = -eyeInv[8 + i] }; return eyeOut }

    /**
     * Holds the track on its spot in the room (founder, Dec 26: "the view on the room moves from the floor"). Google AR corrects its map all
     * the time, and is only steady within some metres of a hold point. So: the track turns with its hold points as well as moving with them,
     * a big track gets a new hold point every few metres you walk (going back uses the old one again), and a correction glides, never jumps.
     */
    private inner class Hold {
        private inner class Pin(val a: Anchor) { var ox = 0f; var oz = 0f; var oy = 0f; var turn = 0f }
        private val pins = ArrayList<Pin>(); private var now: Pin? = null; private var guess: com.google.ar.core.InstantPlacementPoint? = null
        var x = 0f; var y = 0f; var z = 0f; var yaw = 0f                                   // the board's middle and turn, as shown
        private var lx = 0f; private var ly = 0f; private var lz = 0f; private var lyaw = 0f  // what the hold point said last
        private var rx = 0f; private var ry = 0f; private var rz = 0f; private var ryaw = 0f  // still to glide away
        private var lastT = 0f; private var checked = 0f; private var slid = 0f; private var saidSlid = 0f
        private val t = FloatArray(4)
        fun clear() { for (p in pins) p.a.detach(); pins.clear(); now = null; guess = null }
        private fun turnOf(a: Anchor): Float { val q = a.pose.xAxis; return Math.toDegrees(atan2(-q[2].toDouble(), q[0].toDouble())).toFloat() }
        private fun norm(d: Float): Float { var k = d % 360f; if (k > 180f) k -= 360f; if (k < -180f) k += 360f; return k }
        private fun tie(p: Pin) { val a = turnOf(p.a); val r = Math.toRadians(a.toDouble()); val c = cos(r).toFloat(); val n = sin(r).toFloat(); val dx = x - p.a.pose.tx(); val dz = z - p.a.pose.tz()
            p.ox = dx * c - dz * n; p.oz = dx * n + dz * c; p.oy = y - p.a.pose.ty(); p.turn = yaw - a }
        private fun read(p: Pin) { val a = turnOf(p.a); val r = Math.toRadians(a.toDouble()); val c = cos(r).toFloat(); val n = sin(r).toFloat()
            t[0] = p.a.pose.tx() + p.ox * c + p.oz * n; t[1] = p.a.pose.ty() + p.oy; t[2] = p.a.pose.tz() - p.ox * n + p.oz * c; t[3] = a + p.turn }
        private fun settle() { lx = x; ly = y; lz = z; lyaw = yaw; rx = 0f; ry = 0f; rz = 0f; ryaw = 0f }
        fun set(hit: com.google.ar.core.HitResult, turn: Float) {
            clear(); val a = hit.createAnchor(); x = a.pose.tx(); y = a.pose.ty(); z = a.pose.tz(); yaw = turn; val p = Pin(a); tie(p); pins.add(p); now = p; settle()
            guess = hit.trackable as? com.google.ar.core.InstantPlacementPoint; lastT = elapsed; checked = elapsed; slid = 0f; saidSlid = 0f
            holdNotes.add("SET " + (if (guess != null) "guessed surface" else "found surface") + String.format(java.util.Locale.US, ", %.1f m", sizeM))
        }
        /** The player moved it on purpose (a pinch): every hold point keeps the new place. */
        fun moveTo(nx: Float, ny: Float, nz: Float) { x = nx; y = ny; z = nz; for (p in pins) if (p === now || p.a.trackingState == TrackingState.TRACKING) tie(p) else p.turn = Float.NaN
            pins.removeAll { p -> p.turn.isNaN().also { if (it) p.a.detach() } }; settle() }
        /** Once a frame, only while the phone knows where it is. */
        fun update(s: Session) {
            var p = now ?: return; val dt = (elapsed - lastT).coerceIn(0f, 0.1f); lastT = elapsed
            if (elapsed - checked > 0.5f) { checked = elapsed; val e = eyeW()
                fun away(q: Pin): Float { val dx = q.a.pose.tx() - e[0]; val dz = q.a.pose.tz() - e[2]; return sqrt(dx * dx + dz * dz) }
                pins.removeAll { q -> (q.a.trackingState == TrackingState.STOPPED && pins.size > 1).also { if (it) q.a.detach() } }
                val best = pins.filter { it.a.trackingState == TrackingState.TRACKING }.minByOrNull { away(it) }
                val mine = if (p in pins && p.a.trackingState == TrackingState.TRACKING) away(p) else 99f
                if (pins.size < 12 && (best == null || away(best) > STEADY_M)) {
                    try { val q = Pin(s.createAnchor(com.google.ar.core.Pose.makeTranslation(e[0], y, e[2]))); tie(q); pins.add(q); now = q; p = q; settleOn(q); holdNotes.add("HOLD new point, ${pins.size} in all") } catch (x: Exception) { }
                } else if (best != null && best !== p && away(best) < mine - 1f) { now = best; p = best; settleOn(best) }
                // set on a guess: once the real floor is known under it, the track goes down (or up) to it
                if (guess != null) { val pl = s.getAllTrackables(Plane::class.java).firstOrNull { it.trackingState == TrackingState.TRACKING && it.subsumedBy == null && it.type == Plane.Type.HORIZONTAL_UPWARD_FACING && it.isPoseInPolygon(com.google.ar.core.Pose.makeTranslation(x, it.centerPose.ty(), z)) }
                    if (pl != null) { guess = null; val d = pl.centerPose.ty() - y; if (kotlin.math.abs(d) < 1.5f) { for (q in pins) q.oy += d; holdNotes.add(String.format(java.util.Locale.US, "HOLD real floor found, moved %.0f cm", d * 100)) } } }
            }
            if (p.a.trackingState != TrackingState.TRACKING) return   // it stays where it was shown last
            read(p); val dx = t[0] - lx; val dy = t[1] - ly; val dz = t[2] - lz; val da = norm(t[3] - lyaw); val far = sqrt(dx * dx + dy * dy + dz * dz)
            if (far > 0.01f || kotlin.math.abs(da) > 0.1f) { rx -= dx; ry -= dy; rz -= dz; ryaw -= da }   // a jump: shown as a glide
            slid += far; if (slid - saidSlid > 0.25f) { saidSlid = slid; holdNotes.add(String.format(java.util.Locale.US, "HOLD corrected %.0f cm so far", slid * 100)) }
            lx = t[0]; ly = t[1]; lz = t[2]; lyaw = t[3]
            val k = kotlin.math.exp(-dt * 2.5f); rx *= k; ry *= k; rz *= k; ryaw *= k
            x = lx + rx; y = ly + ry; z = lz + rz; yaw = lyaw + ryaw
        }
        /** Another hold point takes over: the track stays where it is shown, and glides to where that point has it. */
        private fun settleOn(q: Pin) { read(q); lx = t[0]; ly = t[1]; lz = t[2]; lyaw = t[3]; rx = x - lx; ry = y - ly; rz = z - lz; ryaw = norm(yaw - lyaw) }
    }
    /** Google AR: things stay put within about 8 m of their hold point; half of that, to be sure. */
    private val STEADY_M = 4f

    /** One tap sets the track: its middle at the +, its long side pointing away from you, its size from the slider. */
    private fun placeCorner(hit: com.google.ar.core.HitResult) {
        if (phase != Phase.CORNER_A && phase != Phase.CORNER_B) return
        phi = phiFromCamera(); hold.set(hit, phi); scale = sizeM / track.roomLength()
        boardSizeM = sizeM
        placedAt = elapsed; phase = Phase.PLACED; lastMessage = null
    }

    /** The turn (degrees about up) that points the board's long side (x) the way the camera looks. */
    private fun phiFromCamera(): Float = Math.toDegrees(atan2(-camFz.toDouble(), camFx.toDouble())).toFloat()

    /** Board units into the world: the board's middle at (x, y, z), turned by phi, `sc` metres per board unit. */
    private fun trackModel(x: Float, y: Float, z: Float, phiDeg: Float, sc: Float) {
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, x, y, z)
        Matrix.rotateM(model, 0, phiDeg, 0f, 1f, 0f)
        Matrix.scaleM(model, 0, sc, sc, sc)
        Matrix.translateM(model, 0, -track.sizeX / 2f, 0f, -track.width / 2f)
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
                if (n > 0) { val l = (sum / n).toInt(); cameraLuma = l
                    // the camera picture's own brightness (no extra AR light estimate needed); a gap so it does not flicker
                    if (l > 150) sunLook = true else if (l < 110) sunLook = false }
            }
        } catch (e: Throwable) { /* image not ready this frame */ }
    }

    private fun boardModel() {
        Matrix.setIdentityM(model, 0)
        if (ar) { if (phase != Phase.PLACED) return; phi = hold.yaw; trackModel(hold.x, hold.y, hold.z, phi, scale) }
        System.arraycopy(model, 0, baseModel, 0, 16)
        // the light (founder's final design): the track moves through the board like a map, the leader's stretch in the middle
        val r = race
        if (r != null && lightOn(r)) { updateLight(r); Matrix.translateM(model, 0, track.sizeX / 2f - lightC[0], 0f, track.width / 2f - lightC[2]) }
    }
    /** The board before the track slides (the sky and the ground stay put). */
    private val baseModel = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    private val chaseEye = FloatArray(3); private var chaseInit = false
    // ---------- feel: speed in the camera, shake, kick ----------
    /** 0..1: how fast the ship feels (smoothed), the camera shake (decays), the Warp kick (decays). */
    private var speedFeel = 0f; private var shake = 0f; private var kick = 0f
    private fun feel(r: Race, dt: Float) {
        val want = (r.v / com.metavitae.impossiblerace.engine.Physics.WARP_V).coerceIn(0f, 1f)
        speedFeel += (want - speedFeel) * (dt * 3f).coerceAtMost(1f)
        shake *= kotlin.math.exp(-dt * 6f); kick *= kotlin.math.exp(-dt * 2.4f)
    }
    /** A jolt: x, y, z offsets for the eye, in board units. */
    /** The player's effect settings (Settings): camera shake and speed lines. */
    @Volatile var shakeOn = true; @Volatile var speedLinesOn = true
    private fun jolt(t: Float, size: Float): FloatArray {
        if (!shakeOn) return floatArrayOf(0f, 0f, 0f)
        val a = shake * size
        return floatArrayOf(a * sin(t * 61f) * 0.8f, a * sin(t * 47f + 1.3f), a * sin(t * 53f + 2.1f) * 0.8f)
    }
    private fun onFeelEvents(r: Race, evs: List<Race.Event>) {
        for (e in evs) {
            val q = track.pose(r.s, r.off)
            when (e.type) {
                "HIT" -> { shake = maxOf(shake, 1f); scene.burst(q[0], q[1] + 0.01f, q[2], 26, 0.25f, floatArrayOf(1f, 0.6f, 0.2f)) }
                "SPIN" -> { shake = maxOf(shake, 0.8f); scene.burst(q[0], q[1] + 0.005f, q[2], 22, 0.2f, floatArrayOf(1f, 0.4f, 0.15f)) }
                "LAND" -> if (e.detail == "hill") { shake = maxOf(shake, 0.22f); scene.burst(q[0], q[1] + 0.002f, q[2], 8, 0.08f, Palette.floors[track.drawFloorAt(r.s)]) } else { shake = maxOf(shake, 0.55f); scene.burst(q[0], q[1] + 0.002f, q[2], 18, 0.12f, Palette.floors[track.drawFloorAt(r.s)]) }
                "RAIL" -> { shake = maxOf(shake, 0.4f); val sd = if (e.detail == "left") 1f else -1f
                    scene.burst(q[0] - sin(q[3]) * Track.HALF_W * sd, q[1] + 0.006f, q[2] + cos(q[3]) * Track.HALF_W * sd, 16, 0.18f, floatArrayOf(1f, 0.85f, 0.4f)) }
                "FALL" -> shake = maxOf(shake, 0.5f)
                "USE" -> if (e.detail == "WARP") { kick = 1f; shake = maxOf(shake, 0.5f); scene.burst(q[0], q[1] + 0.01f, q[2], 30, 0.3f, Palette.item(com.metavitae.impossiblerace.engine.Item.WARP)) }
                "SHIELD" -> scene.burst(q[0], q[1] + 0.01f, q[2], 20, 0.18f, Palette.item(com.metavitae.impossiblerace.engine.Item.SHIELD))
            }
        }
        // a skid throws sparks off the outside of the ship
        if (r.skid > 0.25f && r.falling == 0 && frames % 3L == 0L) {
            val q = track.pose(r.s, r.off); val k = track.kappa(r.s); val sd = if (k > 0) -1f else 1f
            scene.burst(q[0] - sin(q[3]) * 0.02f * sd, q[1] + 0.004f, q[2] + cos(q[3]) * 0.02f * sd, 3, 0.1f, floatArrayOf(1f, 0.75f, 0.3f))
        }
    }
    /** Going straight up round a Moon the chase camera cut through it (a grey screen): it goes round instead, and the Moon never hides the ship. */
    private fun clearOfMoons(ship: FloatArray) {
        val e = chaseEye
        for (g in track.segments) if (g.kind == com.metavitae.impossiblerace.engine.Track.Kind.ORBIT) {
            val far = g.mr * 1.08f + 0.01f
            for (n in 0 until 4) {
                val dx = ship[0] - e[0]; val dy = ship[1] - e[1]; val dz = ship[2] - e[2]
                val u = (((g.mx - e[0]) * dx + (g.my - e[1]) * dy + (g.mz - e[2]) * dz) / (dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-9f)).coerceIn(0f, 0.7f)
                val x = e[0] + dx * u - g.mx; val y = e[1] + dy * u - g.my; val z = e[2] + dz * u - g.mz
                val l = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-5f); if (l >= far) break
                val k = (far - l) / l / (1f - u); e[0] += x * k; e[1] += y * k; e[2] += z * k
            }
        }
    }

    /**
     * First person: the eye sits just above the ship's nose and looks where the ship is going (smoothed).
     * Chase: the eye floats a little behind and above the ship, so you see your ship racing in the track.
     */
    private var eyeAt = 0f
    private fun povCamera(r: Race, t: Float, dt: Float, aspect: Float = w / h.toFloat(), chase: Boolean = false) {
        val fo = follow(r)
        val q = track.pose(fo[0], fo[1]); val th = q[3]
        val y = q[1] - fo[2].coerceAtMost(0.12f)
        var dx = kotlin.math.cos(th); var dy = q[4].coerceIn(-1f, 1f) * (if (chase) 0.2f else 0.35f); var dz = kotlin.math.sin(th)
        if (fo[3] > 0) { val sway = kotlin.math.sin(t * 14f) * 0.6f * (fo[3] / 1f); val c = kotlin.math.cos(sway); val sn = kotlin.math.sin(sway); val nx = dx * c - dz * sn; dz = dx * sn + dz * c; dx = nx }
        // through the portal: the camera comes out with the ship instead of gliding across the board
        val gone = track.wrap(fo[0] - eyeAt); if (gone < track.length() / 2 && track.portalWithin(eyeAt, gone + 0.0005f)) { lookInit = false; chaseInit = false }
        eyeAt = fo[0]
        if (!lookInit) { look[0] = dx; look[1] = dy; look[2] = dz; lookInit = true }
        // a race camera turns a little after the ship (not with the rail, like a roller coaster)
        val k = (dt * (if (chase) 3.2f else 5f)).coerceAtMost(1f)
        look[0] += (dx - look[0]) * k; look[1] += (dy - look[1]) * k; look[2] += (dz - look[2]) * k
        val lean = (r.offLane() * 6f).coerceIn(-0.35f, 0.35f)
        if (chase) {
            val hl = sqrt(look[0] * look[0] + look[2] * look[2]).coerceAtLeast(1e-3f); val fx = look[0] / hl; val fz = look[2] / hl
            // the faster you go, the further back and lower the camera sits
            val back = 0.15f + 0.08f * speedFeel + 0.04f * kick; val up = 0.066f - 0.014f * speedFeel
            val tx = q[0] - fx * back; val ty = y + up; val tz = q[2] - fz * back
            if (!chaseInit) { chaseEye[0] = tx; chaseEye[1] = ty; chaseEye[2] = tz; chaseInit = true }
            val kc = (dt * 6f).coerceAtMost(1f); val ky = (dt * 2.5f).coerceAtMost(1f)
            chaseEye[0] += (tx - chaseEye[0]) * kc; chaseEye[1] += (ty - chaseEye[1]) * ky; chaseEye[2] += (tz - chaseEye[2]) * kc
            // coming down a hill the road behind the ship is higher than the ship: the camera stays over it
            if (track.hills.isNotEmpty()) for (b in 1..3) { val sb = track.wrap(fo[0] - back * b / 3f); if (track.hillAt(sb) != null) chaseEye[1] = maxOf(chaseEye[1], track.pose(sb, 0f)[1] + 0.035f) }
            clearOfMoons(q)
            val ux = -kotlin.math.sin(th) * lean * 0.12f; val uz = kotlin.math.cos(th) * lean * 0.12f
            val j = jolt(t, 0.003f)
            val la = rivalLook(r, q[0] + fx * 0.12f, y + 0.012f, q[2] + fz * 0.12f)
            Matrix.setLookAtM(view, 0, chaseEye[0] + j[0], chaseEye[1] + j[1], chaseEye[2] + j[2], la[0], la[1], la[2], ux, 1f, uz)
            // the view widens with speed, and kicks wide when Warp fires
            Matrix.perspectiveM(proj, 0, (60f + 10f * speedFeel + 8f * kick).coerceAtMost(80f), aspect, 0.004f, 60f)
            eyeBoard[0] = chaseEye[0]; eyeBoard[1] = chaseEye[1]; eyeBoard[2] = chaseEye[2]
        } else {
            val ex = q[0] - kotlin.math.cos(th) * 0.02f; val ey = y + 0.045f; val ez = q[2] - kotlin.math.sin(th) * 0.02f
            // lean into a lane change
            val ux = -kotlin.math.sin(th) * lean * 0.35f; val uz = kotlin.math.cos(th) * lean * 0.35f
            val j = jolt(t, 0.002f)
            Matrix.setLookAtM(view, 0, ex + j[0], ey + j[1], ez + j[2], ex + look[0], ey + look[1] - 0.30f, ez + look[2], ux, 1f, uz)
            val fov = (68f + 10f * speedFeel + 8f * kick).coerceAtMost(86f)
            Matrix.perspectiveM(proj, 0, fov, aspect, 0.002f, 60f)
            eyeBoard[0] = ex; eyeBoard[1] = ey; eyeBoard[2] = ez
        }
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        scene.drawStars(vp)
        if (!ar) { Matrix.setIdentityM(model, 0); scene.drawGround(model, view, vp) }
    }

    /**
     * Chase view: when a rival is close ahead, aim a little toward it so it stays in the picture
     * (what makes it look like a race and not a ride). Smoothed, so the camera never jumps between ships.
     */
    private val rivalAim = FloatArray(3); private var rivalW = 0f
    private fun rivalLook(r: Race, x: Float, y: Float, z: Float): FloatArray {
        val a = if (!r.out) r.neighbour(1) else null
        val near = a != null && !a.airborne(track) && a.falling == 0 && r.progress().let { me -> a.progress(track) - me } < 0.45f
        val want = if (near) 0.3f else 0f
        rivalW += (want - rivalW) * 0.05f
        if (near) { val p = track.pose(a!!.s, a.off); rivalAim[0] = p[0]; rivalAim[1] = p[1]; rivalAim[2] = p[2] }
        return floatArrayOf(x + (rivalAim[0] - x) * rivalW, y + (rivalAim[1] - y) * rivalW * 0.5f, z + (rivalAim[2] - z) * rivalW)
    }

    /** Speed lines over the chase / first-person picture: from step 2 up, strongest in Warp. */
    private fun speedLines(r: Race, t: Float, aspect: Float) {
        if (!speedLinesOn) return
        val sp = com.metavitae.impossiblerace.engine.Physics.STEP_V
        val k = (((r.v - sp[1]) / (com.metavitae.impossiblerace.engine.Physics.WARP_V - sp[1])).coerceIn(0f, 1f) * 1.05f + kick * 0.6f).coerceAtMost(1f)
        if (k > 0.03f && r.falling == 0) scene.drawSpeedLines(k, t, aspect)
    }

    /** The camera's place in board units (table view), for the sounds. */
    private fun eyeFromView() {
        val iv = FloatArray(16); Matrix.invertM(iv, 0, view, 0)
        val im = FloatArray(16); Matrix.invertM(im, 0, model, 0)
        val cw = floatArrayOf(iv[12], iv[13], iv[14], 1f); val cb = FloatArray(4)
        Matrix.multiplyMV(cb, 0, im, 0, cw, 0)
        eyeBoard[0] = cb[0]; eyeBoard[1] = cb[1]; eyeBoard[2] = cb[2]
    }

    /**
     * Sounds placed in the scene, about 20 times a second: louder when near, left or right as seen on the screen,
     * pitch up when coming closer and down when going away (Doppler, made stronger than real so it can be heard).
     */
    private fun audio(r: Race, dt: Float, firstPerson: Boolean) {
        audioDt += dt
        if (frames % 3L != 0L || onAudio == null) return
        val step = audioDt.coerceAtLeast(1e-3f); audioDt = 0f
        val out = ArrayList<AudioSrc>()
        val tmpV = FloatArray(4); val mv = FloatArray(16); Matrix.multiplyMM(mv, 0, view, 0, model, 0)
        fun place(key: String, name: String, x: Float, y: Float, z: Float, base: Float, rate0: Float) {
            val dx = x - eyeBoard[0]; val dy = y - eyeBoard[1]; val dz = z - eyeBoard[2]
            val d = sqrt(dx * dx + dy * dy + dz * dz)
            val vr = prevD[key]?.let { (d - it) / step } ?: 0f
            prevD[key] = d
            val C = 0.9f
            val dop = (C / (C + vr.coerceIn(-0.6f, 0.6f)))
            Matrix.multiplyMV(tmpV, 0, mv, 0, floatArrayOf(x, y, z, 1f), 0)
            val pan = (kotlin.math.atan2(tmpV[0], -tmpV[2]) / 1.2f).coerceIn(-1f, 1f)
            val vol = base * (0.5f / (d + 0.25f)).coerceIn(0.12f, 1f)
            out.add(AudioSrc(key, name, vol, pan, (rate0 * dop).coerceIn(0.5f, 2f)))
        }
        val sp = r.v / com.metavitae.impossiblerace.engine.Physics.WARP_V
        if (running) {
            val q = track.pose(r.s, r.off)
            if (firstPerson) out.add(AudioSrc("me", "whoosh", 0.25f + 0.45f * sp, 0f, 0.6f + 0.9f * sp))
            else place("me", "whoosh", q[0], q[1], q[2], 0.35f + 0.5f * sp, 0.6f + 0.9f * sp)
            // the engine climbs with speed (a step up is heard), a hiss while skidding
            val close = cam != Cam.TABLE
            val eng = (0.55f + 1.2f * sp + 0.25f * kick).coerceIn(0.5f, 2f)
            if (close) out.add(AudioSrc("engine", "engine", 0.30f + 0.30f * sp, 0f, eng))
            else place("engine", "engine", q[0], q[1], q[2], 0.35f + 0.3f * sp, eng)
            if (r.skid > 0.08f && r.falling == 0) out.add(AudioSrc("skid", "skidloop", (r.skid * 0.9f).coerceAtMost(0.8f), 0f, 0.9f + 0.4f * r.skid))
            r.ghost()?.let { g -> if (g[3] == 0f) { val gq = track.pose(g[0], g[1]); place("ghost", "whoosh", gq[0], gq[1], gq[2], 0.35f, 0.75f) } }
            for (th in r.things.toTypedArray()) if (th.isRocket()) { val tq = track.pose(th.s, th.off); place("rk" + System.identityHashCode(th), "rocketloop", tq[0], tq[1], tq[2], 0.8f, 1.0f) }
            for ((i, c) in r.crossings.withIndex()) r.meteor(c)?.let { mt ->
                val p0 = track.pose(c.s, 0f); val th = p0[3]
                place("mt$i", "meteorloop", p0[0] - sin(th) * mt[0], p0[1] + 0.015f, p0[2] + cos(th) * mt[0], 0.7f, 1.0f)
            }
        }
        val keep = out.map { it.key }.toSet(); prevD.keys.retainAll(keep)
        onAudio?.invoke(if (paused) emptyList() else out)
    }

    /** The other view in the small window: first person while on the table view, the table while in first person. */
    private fun drawPip(t: Float, dt: Float, mainIsPov: Boolean) {
        val p = pip ?: return; val r = race ?: return
        if (!pipOn || phase != Phase.PLACED) return
        GLES20.glViewport(p[0], p[1], p[2], p[3])
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST); GLES20.glScissor(p[0], p[1], p[2], p[3])
        GLES20.glClearColor(0.02f, 0.02f, 0.06f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val aspect = p[2] / p[3].toFloat()
        // the small window shows the NEXT view (founder: the small window is the view switch): track → chase → 1st person → track
        if (mainIsPov && cam == Cam.POV) {
            if (ar) {
                drawBackground()
                System.arraycopy(arView, 0, view, 0, 16)
                // same camera, fitted to the small window
                System.arraycopy(arProj, 0, proj, 0, 16); proj[0] = proj[5] / aspect
                Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
            } else spaceCamera(aspect)
            boardModel()
            if (!ar) scene.drawGround(baseModel, view, vp)
            sky.draw(baseModel, view, vp, t)
            drawWorld(r, t, 1f, hidePlayer = false, pip = true, beacon = true, chase = false, close = false)
        } else {
            val pc = cam == Cam.TABLE   // main = track: the window shows the chase; main = chase: it shows 1st person
            povCamera(r, t, dt, aspect, chase = pc)
            Matrix.setIdentityM(model, 0)
            sky.draw(model, view, vp, t)
            drawWorld(r, t, 1f, hidePlayer = !pc, pip = true, beacon = false, chase = pc, close = true)
        }
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glClearColor(0.035f, 0.04f, 0.12f, 1f)
    }

    /**
     * No camera picture: you stand on the ground next to the track with your eyes about 1.5 m up, at the size
     * the slider set. A table-size track is seen from above; a 10 m track from ground level, its floors at chest height.
     * One finger drag turns around the track and changes the height, two fingers pinch to come closer.
     */
    // ---------- the radar globes (founder): the track is seen only inside the ships' globes ----------
    /** Radar level 1 (every ship for now; upgrades come with the spaceport): how much track round a ship its globe reveals. */
    private val radarR = 0.375f
    /** The radar globes are OFF in Six Suns GP (founder, Nov 11: "too crazy to watch"; kept for Admiralty of the Suns). */
    private val GLOBES = false
    /** How much a globe magnifies the miniature track in the board views (the canvas was shrunk this much to fit the board). */
    private val globeZoom = Track.CANVAS
    private val mm = FloatArray(16); private val gc4 = FloatArray(4); private val gw4 = FloatArray(4)
    /** Where the ships are (track units): the player (unless out) and every rival still racing. */
    private fun shipSpots(r: Race): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        if (!r.out) { val q = track.pose(r.s, r.off); out.add(floatArrayOf(q[0], q[1] + 0.01f - r.low(), q[2])) }
        for (rv in r.rivals) if (!rv.out) { val q = track.pose(rv.s, rv.off); out.add(floatArrayOf(q[0], q[1] + 0.01f - rv.low(track), q[2])) }
        return out
    }
    /** Ships close together share one globe (no double pictures): {x, y, z, radius} in track units. */
    private fun globes(r: Race): List<FloatArray> {
        val spots = shipSpots(r); val used = BooleanArray(spots.size); val out = ArrayList<FloatArray>()
        for (i in spots.indices) {
            if (used[i]) continue
            val grp = arrayListOf(spots[i]); used[i] = true
            var grew = true
            while (grew) { grew = false
                for (j in spots.indices) if (!used[j] && grp.any { g -> val dx = g[0] - spots[j][0]; val dy = g[1] - spots[j][1]; val dz = g[2] - spots[j][2]; dx * dx + dy * dy + dz * dz < (radarR * 1.5f) * (radarR * 1.5f) }) { grp.add(spots[j]); used[j] = true; grew = true } }
            val cx = grp.sumOf { it[0].toDouble() }.toFloat() / grp.size; val cy = grp.sumOf { it[1].toDouble() }.toFloat() / grp.size; val cz = grp.sumOf { it[2].toDouble() }.toFloat() / grp.size
            val spread = grp.maxOf { sqrt((it[0] - cx) * (it[0] - cx) + (it[1] - cy) * (it[1] - cy) + (it[2] - cz) * (it[2] - cz)) }
            out.add(floatArrayOf(cx, cy, cz, radarR + spread))
        }
        return out
    }
    /**
     * Draw the world as the radar allows. Always: what belongs in space (Moons, asteroids; the Sun and planets are the sky).
     * Board views (close = false): the whole lap lies in miniature over the board but is only seen inside each globe,
     * magnified round its ships. Close views (chase, 1st person): the track shows only within the radar's reach.
     * Spectators (out or watching) also get a faint outline of the whole track.
     */
    private fun drawWorld(r: Race?, t: Float, rise: Float, hidePlayer: Boolean, pip: Boolean, beacon: Boolean, chase: Boolean, close: Boolean) {
        scene.eye = if (close && !chase) eyeBoard else null
        if (r == null || rise < 0.98f || !lightOn(r)) {
            scene.globe[3] = 0f; scene.draw(model, view, vp, r, t, rise, hidePlayer = hidePlayer, pip = pip, beacon = beacon, drift = true, chase = chase)
            if (!pip && !close) tags = emptyList()
            return
        }
        updateLight(r)
        val scl = sqrt(model[0] * model[0] + model[1] * model[1] + model[2] * model[2])
        scene.drawSpace(model, view, vp, t)
        // 1. the light: the leader's stretch of track, clear and bright; seen from afar as a big glow
        val lr = lightR()
        clipTo(model, lightC[0], lightC[1], lightC[2], lr, scl)
        scene.draw(model, view, vp, r, t, rise, hidePlayer = hidePlayer, pip = pip, beacon = beacon, drift = true, chase = chase)
        scene.globe[3] = 0f
        // (no glowing shell round the action any more: founder, Nov 12, "a weird lighted window"; the track just dissolves at the edge)
        // 2. whoever falls out of the light races inside their own radar sphere (bigger the further back)
        val newTags = ArrayList<FloatArray>()
        val lead = leadProgress(r)
        for (sp in shipsOut(r, lr)) {
            val gap = ((lead - sp[3]) / kotlin.math.max(r.v, com.metavitae.impossiblerace.engine.Physics.STEP_V[0])).coerceAtLeast(0f)
            val rad = radarR * (1f + (gap / 8f).coerceIn(0f, 1f)) * (if (sp[4] < 0f) r.partX(4) else 1f)   // your Radar part makes your sphere bigger
            System.arraycopy(model, 0, mm, 0, 16)
            // far behind: the sphere waits at the edge of the view (the gap is written on it)
            val dx = lightC[0] - sp[0]; val dy = lightC[1] - sp[1]; val dz = lightC[2] - sp[2]; val d = sqrt(dx * dx + dy * dy + dz * dz)
            val cap = lr * 1.9f
            if (!close && d > cap) { val k = 1f - cap / d; Matrix.translateM(mm, 0, dx * k, dy * k, dz * k) }
            clipTo(mm, sp[0], sp[1], sp[2], rad, scl)
            scene.draw(mm, view, vp, r, t, rise, hidePlayer = hidePlayer, pip = true, beacon = beacon && sp[4] < 0f, drift = true, chase = chase)   // your sphere keeps your marker
            scene.globe[3] = 0f
            scene.drawShell(mm, vp, sp[0], sp[1], sp[2], rad, t)
            if (!close && !pip) screenPx(mm, sp[0], sp[1] + rad, sp[2])?.let { px -> newTags.add(floatArrayOf(px[0], px[1], gap, sp[4])) }
        }
        if (!close && !pip) tags = newTags
    }

    // ---------- the photo stop (founder, Nov 12: "a track so big that a kid could ride one of the ships for a photo") ----------
    /** Which ship is parked by the viewer: -2 none, -1 the player's (the host's when watching), else a rival's index. */
    @Volatile var parkWho = -2
    /** PAUSE in a solo race (founder, Nov 12: "choose the size of the tracks they watch or running to the loo"). */
    @Volatile var paused = false
    private var parkedFor = -3; private val parkAt = FloatArray(4); private var parkYaw = 0f
    private val pkA = FloatArray(16); private val pkB = FloatArray(16); private val pkW = FloatArray(4)
    private fun drawPark(r: Race, t: Float) {
        if (!ar || parkWho == -2 || phase != Phase.PLACED || scale <= 0f) { parkedFor = -3; return }
        if (parkedFor != parkWho) {
            // 1.4 m in front of you, on the floor or table, side on (so the whole ship is in the photo)
            if (!Matrix.invertM(pkA, 0, view, 0)) return
            var fx = -pkA[8]; var fz = -pkA[10]; val fl = sqrt(fx * fx + fz * fz).coerceAtLeast(0.001f); fx /= fl; fz /= fl
            pkW[0] = pkA[12] + fx * 1.4f; pkW[1] = hold.y; pkW[2] = pkA[14] + fz * 1.4f; pkW[3] = 1f
            if (!Matrix.invertM(pkB, 0, baseModel, 0)) return
            Matrix.multiplyMV(parkAt, 0, pkB, 0, pkW, 0)
            // side on to you: the ship's nose (+x) at right angles to where you look (board turned by phi degrees)
            parkYaw = -Math.toDegrees(kotlin.math.atan2(fx.toDouble(), -fz.toDouble())).toFloat() - phi
            parkedFor = parkWho
        }
        val rv = if (parkWho >= 0) r.rivals.getOrNull(parkWho) else null
        val k = if (parkWho < 0) r.me - 1 else rv?.ship ?: return
        val c = rv?.color ?: com.metavitae.impossiblerace.engine.Rival.colorOf(r.me)
        scene.drawParked(baseModel, vp, k, c, parkAt[0], parkAt[1] + 0.02f / scale, parkAt[2], parkYaw, 1.2f / (0.076f * scale), t)   // about 1.2 m long
    }

    // ---------- the light (founder's final design, Nov 11) ----------
    /** On while the player races (spectators see the whole track, free to move); only for the long tracks. */
    fun lightOn(r: Race): Boolean = LIGHT && !r.out && !spectating && track.width > 1.01f
    /** OFF (founder, Nov 15: the radar spheres "take away the beauty of the game graphics" and make it laggy): the whole track always shows, one draw pass. */
    private val LIGHT = false
    /** The light's centre (track units): eases after the leader. */
    private val lightC = FloatArray(3); private var lightInit = false; private var lightFrame = -1L
    /** Half the board: the stretch the light shows (today's board size, the slider's metres). */
    private fun lightR(): Float {
        val r = 0.5f * track.sizeX / track.width.coerceAtLeast(1f)
        // in the room the action stays within the camera's steady range, about 4 m round the spot (bigger sizes = bigger ships, not a wider stretch)
        return if (ar && phase == Phase.PLACED && scale > 0f) kotlin.math.min(r, 4f / scale) else r
    }
    private fun updateLight(r: Race) {
        if (lightFrame == frames) return
        lightFrame = frames
        val lead = r.order().firstOrNull()
        val q = if (lead == null) track.pose(r.s, r.off) else track.pose(lead.s, lead.off)
        val y = q[1] - (lead?.low(track) ?: r.low())
        if (!lightInit) { lightC[0] = q[0]; lightC[1] = y; lightC[2] = q[2]; lightInit = true }
        val k = 0.06f
        lightC[0] += (q[0] - lightC[0]) * k; lightC[1] += (y - lightC[1]) * k; lightC[2] += (q[2] - lightC[2]) * k
    }
    /** How far the leader has come (race distance). */
    private fun leadProgress(r: Race): Float {
        var p = if (r.out) 0f else r.progress()
        for (rv in r.rivals) if (!rv.out) p = kotlin.math.max(p, rv.progress(track))
        return p
    }
    /** Ships outside the light: {x, y, z, race distance, who (-1 = the player, else the rival's index)}. */
    private fun shipsOut(r: Race, lr: Float): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        fun add(s0: Float, off: Float, drop: Float, prog: Float, who: Int) {
            val q = track.pose(s0, off); val y = q[1] + 0.01f - drop
            val dx = q[0] - lightC[0]; val dy = y - lightC[1]; val dz = q[2] - lightC[2]
            if (dx * dx + dy * dy + dz * dz > (lr * 0.92f) * (lr * 0.92f)) out.add(floatArrayOf(q[0], y, q[2], prog, who.toFloat()))
        }
        if (!r.out) add(r.s, r.off, r.low(), r.progress(), -1)
        for ((i, rv) in r.rivals.withIndex()) if (!rv.out) add(rv.s, rv.off, rv.low(track), rv.progress(track), i)
        return out
    }
    /** Clip the next pass to a sphere given in the model's units. */
    private fun clipTo(m: FloatArray, x: Float, y: Float, z: Float, rad: Float, scl: Float) {
        gc4[0] = x; gc4[1] = y; gc4[2] = z; gc4[3] = 1f; Matrix.multiplyMV(gw4, 0, m, 0, gc4, 0)
        scene.globe[0] = gw4[0]; scene.globe[1] = gw4[1]; scene.globe[2] = gw4[2]; scene.globe[3] = rad * scl
    }
    /** A model point on the screen, in pixels (null when behind the camera). */
    private fun screenPx(m: FloatArray, x: Float, y: Float, z: Float): FloatArray? {
        Matrix.multiplyMM(mvpTmp, 0, vp, 0, m, 0)
        pv[0] = x; pv[1] = y; pv[2] = z; pv[3] = 1f; Matrix.multiplyMV(pw, 0, mvpTmp, 0, pv, 0)
        if (pw[3] <= 0f) return null
        return floatArrayOf((pw[0] / pw[3] + 1f) * 0.5f * w, (1f - pw[1] / pw[3]) * 0.5f * h)
    }
    /** The gap labels for the spheres (screen x, y in pixels, seconds behind the leader, who): read by the race screen. */
    @Volatile var tags: List<FloatArray> = emptyList()

    // ---------- spectators: a snap of the picture ----------
    @Volatile var snapWanted = false
    var onSnap: ((android.graphics.Bitmap) -> Unit)? = null
    private fun takeSnap() {
        val buf = java.nio.ByteBuffer.allocateDirect(w * h * 4).order(java.nio.ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888); buf.rewind(); bmp.copyPixelsFromBuffer(buf)
        val flip = android.graphics.Matrix().apply { preScale(1f, -1f) }
        val up = android.graphics.Bitmap.createBitmap(bmp, 0, 0, w, h, flip, false); bmp.recycle()
        onSnap?.invoke(up)
    }

    private val glide = FloatArray(2); private var glideInit = false
    private fun spaceCamera(aspect: Float = w / h.toFloat()) {
        Matrix.perspectiveM(proj, 0, 52f, aspect, 0.004f, 60f)
        // a long lap's board is CANVAS times bigger; the view keeps today's size and glides along with the ship
        val k = track.width.coerceAtLeast(1f); val sxOld = track.sizeX / k
        val widthM = sizeM / sxOld
        val eyeH = ((1.5f / widthM).coerceIn(0.05f, 1.4f) * (pitch / 52f)).coerceIn(0.03f, 2f) * kotlin.math.max(1f, zoom / 1.6f)
        val reach = (kotlin.math.max(sxOld, 1f) * 0.5f + 0.45f) * zoom
        val yw = Math.toRadians(yaw.toDouble())
        var cx = track.sizeX / 2f; var cz = track.width / 2f
        val r0 = race
        if (k > 1.01f && r0 != null && !lightOn(r0)) {
            // follow your ship (or the one you watch); zoomed far out, ease back to the whole board
            val fo = follow(r0); val q = track.pose(fo[0], fo[1])
            val wide = ((zoom - 1.6f) / (2.2f * k - 1.6f)).coerceIn(0f, 1f)
            val tx = q[0] + (cx - q[0]) * wide; val tz = q[2] + (cz - q[2]) * wide
            if (!glideInit) { glide[0] = tx; glide[1] = tz; glideInit = true }
            glide[0] += (tx - glide[0]) * 0.08f; glide[1] += (tz - glide[1]) * 0.08f
            cx = glide[0]; cz = glide[1]
        }
        val ex = cx + (reach * sin(yw)).toFloat(); val ez = cz + (reach * cos(yw)).toFloat()
        val j = jolt(elapsed, 0.012f * reach)
        Matrix.setLookAtM(view, 0, ex + j[0], eyeH + j[1], ez + j[2], cx, kotlin.math.min(eyeH * 0.35f, 0.12f), cz, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        scene.drawStars(vp)
    }

    private fun drawBackground() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(bgProg)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(bgProg, "k"), 0.85f - 0.25f * sunK)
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

        fun arAvailable(ctx: Context): Boolean = try {
            var a = ArCoreApk.getInstance().checkAvailability(ctx)
            var tries = 0
            while (a.isTransient && tries < 4) { Thread.sleep(120); a = ArCoreApk.getInstance().checkAvailability(ctx); tries++ }
            a == ArCoreApk.Availability.SUPPORTED_INSTALLED
        } catch (e: Throwable) { false }
    }
}
