package com.metavitae.impossiblerace

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The test plan, the LightComm way: numbered steps in one list, run in order inside the real app,
 * every step MEASURED by the app and saved to a dated results folder on the phone
 * (Download/ImpossibleRace/tests/<run>/). Each step starts with 3-2-1 and a beep and ends with two beeps.
 * Hold TEST 2 s on the home screen to start over (always asks first); tap a step to run it again alone.
 * Starting over makes a NEW dated folder, so earlier results stay on the phone.
 */
object TestPlan {
    /** What the person does, in at most 3 short steps. `ar` = needs Google AR. `secs` = how long the step records.
     *  `focus` = the button the step is about: it pulses during the step (UPDOWN, STEER, FIRE, VIEW).
     *  Steps without `ar` never use the camera, on any phone (less heat, no track setting before each step). */
    class Step(val id: String, val title: String, val todo: List<String>, val ar: Boolean, val secs: Int, val give: String? = null, val focus: String? = null)

    val steps = listOf(
        Step("T1", "Set the track", listOf("Point the phone at the floor or table.", "Aim the + at the middle.", "Tap SET TRACK HERE."), true, 60),
        Step("T2", "Plain white table", listOf("Find a plain white table or sheet.", "Point the phone at it and move slowly.", "Tap SET TRACK HERE."), true, 60),
        Step("T3", "Track stays put", listOf("Set the track.", "Walk slowly around it (or through it) once.", "Keep the track in view."), true, 30),
        Step("T4", "Speed steps", listOf("Tap ▲ until step 3.", "Then tap ▼ until step 1.", "Slowly: one tap a second."), false, 15, focus = "UPDOWN"),
        Step("T5", "Steering", listOf("Tap left side, then right side.", "Do it 4 times each.", "Tap ▲ and do it again."), false, 25, focus = "STEER"),
        Step("T6", "Warp", listOf("Tap FIRE now (it pulses).", "That is your Warp.", "Keep driving."), false, 12, "WARP", "FIRE"),
        Step("T7", "Shot and empty", listOf("Tap FIRE now. Twice.", "The 2nd tap is empty: fine.", "The oil drops behind your ship."), false, 15, "SLICK", "FIRE"),
        Step("T8", "Rocket", listOf("Tap FIRE now (it pulses).", "A rocket flies off.", "Watch it fizzle out."), false, 10, "ROCKET", "FIRE"),
        Step("T9", "One full lap", listOf("Drive one full lap.", "Ramps: be on the step the arrows show.", "Through the portal at the end."), false, 70),
        Step("T10", "Ghost race", listOf("Drive two more laps.", "Race the ghost of your best lap.", "Fire at it if you get a rocket."), false, 90),
        Step("T11", "Frame rate", listOf("Put the phone down.", "The ship drives itself for 30 s.", "Do nothing."), false, 30),
        Step("T12", "Sound and colour", listOf("Turn the sound up.", "The ship drives itself.", "Listen and watch the edges flash."), false, 20),
        Step("T13", "Three views", listOf("Tap the small window (it pulses).", "Twice: see all 3 views.", "Steer a little in each."), false, 25, focus = "VIEW"),
        Step("T14", "Ramps", listOf("Take a ramp on the right step.", "Take the next one too slow (step 1).", "Watch the ship fall and come back."), false, 70),
        Step("T15", "Guided lap", listOf("Do what each line says.", "The race slows down for each lesson.", "Finish the lap through the portal."), false, 120),
        Step("T16", "A planet", listOf("Sun Auren, planet Miel: glue pools.", "Green pool ahead? Change lane.", "Floor arrows push you: steer back."), false, 45),
        Step("T17", "The Six Suns", listOf("Watch the sky behind the track.", "Six Suns, one after another.", "Do nothing: just look."), false, 36),
        Step("T19", "Moon pass", listOf("Watch for the MOON PASS sign.", "Be on its step: the check turns green.", "Orbit the Moon to the far ramp."), false, 75),
        Step("T20", "Out and watching", listOf("Your ship is knocked out at 4 s.", "Watch: tap the screen to switch ships.", "The race goes on to the end."), false, 210),
        Step("T18", "Rivals", listOf("A 3-lap race against 5 rivals.", "Pass them; go round a blocked lane.", "Finish and see your place."), false, 150),
    )

    enum class Status { NOT_RUN, PASS, FAIL, SKIPPED }

    private fun prefs(c: Context) = c.getSharedPreferences("tests", Context.MODE_PRIVATE)
    private val listSig = steps.joinToString(",") { it.id }

    /** The dated results folder of this round (a new one after every start over). */
    fun run(c: Context): String {
        val p = prefs(c)
        if (p.getString("sig", "") != listSig || p.getString("run", null) == null) startOver(c)
        return p.getString("run", "")!!
    }

    fun startOver(c: Context) {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        prefs(c).edit().clear().putString("sig", listSig).putString("run", stamp).apply()
    }

    fun status(c: Context, id: String): Status = try { Status.valueOf(prefs(c).getString("st.$id", "NOT_RUN")!!) } catch (e: Exception) { Status.NOT_RUN }
    fun result(c: Context, id: String): String = prefs(c).getString("res.$id", "") ?: ""

    fun save(c: Context, id: String, st: Status, line: String) {
        run(c)
        prefs(c).edit().putString("st.$id", st.name).putString("res.$id", line).apply()
    }

    /** The next step to run: the first that has not been run (null when all are done). */
    fun next(c: Context): Step? = steps.firstOrNull { status(c, it.id) == Status.NOT_RUN }

    fun summary(c: Context): String = steps.joinToString("\n") { s ->
        val st = status(c, s.id); "${s.id} ${s.title}: ${st.name}" + result(c, s.id).let { if (it.isEmpty()) "" else " | $it" }
    }
}
