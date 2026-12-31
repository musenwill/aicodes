package io.github.musenwill.pedesis

import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import io.github.musenwill.pedesis.core.HitSound
import io.github.musenwill.pedesis.core.Model
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.util.concurrent.Executor
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The Android glue, driven for real under Robolectric: touches go through the view hierarchy,
 * the settle runs, the model changes. Promote.md sections 4 to 6.
 * Run on the newest Android as [AppTest] and on the oldest supported one as [AppMinSdkTest],
 * because the system bar and back handling differ between the two.
 */
abstract class AppScenarios {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var view: BallView
    private lateinit var button: ClearButton
    private val recording = RecordingSound()
    private val density get() = activity.resources.displayMetrics.density

    @Before fun setUp() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        view = activity.findViewById(R.id.canvas)
        button = activity.findViewById(R.id.clear)
        view.hitSound = recording
        view.settleExecutor = Executor { it.run() }      // settle synchronously in tests
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** One finger, as a real touch panel reports it (MotionEvent.obtain's shortcut leaves the tool type UNKNOWN). */
    private fun touch(action: Int, x: Float, y: Float) {
        val now = System.nanoTime() / 1_000_000
        val finger = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val at = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y })
        val event = MotionEvent.obtain(now, now, action, 1, finger, at, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        activity.dispatchTouchEvent(event)
        event.recycle()
    }

    /** Draws a closed loop of radius r around (cx, cy), then lifts the finger. */
    private fun drawLoop(cx: Float, cy: Float, r: Float, moves: Int = 120) {
        touch(MotionEvent.ACTION_DOWN, cx + r, cy)
        for (i in 1..moves) {
            val a = 2 * Math.PI * i / moves
            touch(MotionEvent.ACTION_MOVE, cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat())
        }
        touch(MotionEvent.ACTION_UP, cx + r, cy)
        idle()
    }

    private fun drawLoop() = drawLoop(view.width / 2f, view.height / 2f, 400f)

    /** An open stroke across the canvas, then the finger up. */
    private fun drawOpenStroke() {
        touch(MotionEvent.ACTION_DOWN, 200f, 400f)
        for (i in 1..60) touch(MotionEvent.ACTION_MOVE, 200f + 8f * i, 400f + 2f * i)
        touch(MotionEvent.ACTION_UP, 200f + 8f * 60, 400f + 2f * 60)
        idle()
    }

    /**
     * Draws [stroke] with the judge held back, then lets the verdict in while nothing touches the
     * screen. Tells whether the canvas then asked for a redraw by itself, which on a phone is the
     * only thing that can put the ball on screen or start the fade.
     */
    private fun verdictArrivesAlone(stroke: () -> Unit): Boolean {
        lateinit var judge: Runnable
        view.settleExecutor = Executor { judge = it }
        stroke()
        shadowOf(view).clearWasInvalidated()      // forget the redraw the finger-up asked for
        judge.run()                               // the verdict comes back on the main thread
        idle()
        return shadowOf(view).wasInvalidated()
    }

    @Test fun `keeps the screen on and the canvas fills the window`() {
        assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
        val decor = activity.window.decorView
        assertEquals(decor.width, view.width)
        assertEquals(decor.height, view.height)
        val root = view.parent as ViewGroup
        assertTrue("button is the last child, so it draws above the canvas", root.getChildAt(root.childCount - 1) === button)
    }

    @Test fun `button is 48dp across and 32dp from the left and bottom edges`() {
        val root = view.parent as View
        assertEquals(48f * density, button.width.toFloat(), 1f)
        assertEquals(48f * density, button.height.toFloat(), 1f)
        assertEquals(32f * density, button.left.toFloat(), 1f)
        assertEquals(32f * density, (root.height - button.bottom).toFloat(), 1f)
    }

    @Test fun `a drawn loop becomes a ball and locks the canvas`() {
        drawLoop()
        assertEquals(Model.State.RUNNING, view.session.model.state)
        assertEquals(1, view.session.model.balls.size)
        // touches no longer draw
        touch(MotionEvent.ACTION_DOWN, 50f, 50f); touch(MotionEvent.ACTION_MOVE, 80f, 80f); touch(MotionEvent.ACTION_UP, 80f, 80f)
        idle()
        assertEquals(Model.State.RUNNING, view.session.model.state)
        assertNull(view.session.model.wet)
    }

    @Test fun `the ball appears without another touch`() {
        assertTrue("the canvas must ask for a redraw once the verdict is in", verdictArrivesAlone { drawLoop() })
        assertEquals(Model.State.RUNNING, view.session.model.state)
    }

    @Test fun `a failed stroke starts fading without another touch`() {
        assertTrue("the canvas must ask for a redraw once the verdict is in", verdictArrivesAlone { drawOpenStroke() })
        assertEquals(Model.State.BLANK, view.session.model.state)
        assertEquals(1, view.session.model.fadingStrokes(0).size)
    }

    @Test fun `an open stroke fades away and the canvas stays drawable`() {
        drawOpenStroke()
        assertEquals(Model.State.BLANK, view.session.model.state)
        assertTrue(view.session.model.balls.isEmpty())
        assertEquals(1, view.session.model.fadingStrokes(0).size)
        drawLoop()
        assertEquals(Model.State.RUNNING, view.session.model.state)
    }

    @Test fun `a figure of eight drawn in one stroke gets a ball in each loop`() {
        val cx = view.width / 2f; val cy = view.height / 2f; val r = 300f
        touch(MotionEvent.ACTION_DOWN, cx, cy)                                       // where the two loops touch
        for (i in 1..120) { val a = Math.PI / 2 + 2 * Math.PI * i / 120; touch(MotionEvent.ACTION_MOVE, cx + (r * cos(a)).toFloat(), cy - r + (r * sin(a)).toFloat()) }
        for (i in 1..120) { val a = 3 * Math.PI / 2 + 2 * Math.PI * i / 120; touch(MotionEvent.ACTION_MOVE, cx + (r * cos(a)).toFloat(), cy + r + (r * sin(a)).toFloat()) }
        touch(MotionEvent.ACTION_UP, cx, cy)
        idle()
        val balls = view.session.model.balls
        assertEquals(2, balls.size)
        assertTrue("one in the upper loop", balls.any { hypot(it.x - cx, it.y - (cy - r)) < 1.0 })
        assertTrue("one in the lower loop", balls.any { hypot(it.x - cx, it.y - (cy + r)) < 1.0 })
    }

    @Test fun `the clear button blanks everything`() {
        drawLoop()
        button.performClick()
        idle()
        assertEquals(Model.State.BLANK, view.session.model.state)
        assertTrue(view.session.model.balls.isEmpty())
        assertNull(view.session.model.ink)
    }

    @Test fun `a stroke that starts on the button does not draw`() {
        val cx = button.left + button.width / 2f; val cy = button.top + button.height / 2f
        touch(MotionEvent.ACTION_DOWN, cx, cy); touch(MotionEvent.ACTION_MOVE, cx + 200f, cy - 300f); touch(MotionEvent.ACTION_UP, cx + 200f, cy - 300f)
        idle()
        assertEquals(Model.State.BLANK, view.session.model.state)
        assertNull(view.session.model.wet)
    }

    @Test fun `the button counts a click only when the finger releases inside it`() {
        var clicks = 0
        button.setOnClickListener { clicks++ }
        val cx = button.left + button.width / 2f
        val cy = button.top + button.height / 2f
        touch(MotionEvent.ACTION_DOWN, cx, cy)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(150))   // past the tap timeout
        assertTrue("pressed while held", button.isPressed)
        touch(MotionEvent.ACTION_MOVE, button.right + 60f, cy)
        touch(MotionEvent.ACTION_UP, button.right + 60f, cy)
        idle()
        assertEquals("slid off before releasing: no click", 0, clicks)
        touch(MotionEvent.ACTION_DOWN, cx, cy)
        touch(MotionEvent.ACTION_UP, cx, cy)
        idle()
        assertEquals(1, clicks)
    }

    @Test fun `back does nothing`() {
        drawLoop()
        @Suppress("DEPRECATION")
        activity.onBackPressed()
        assertFalse(activity.isFinishing)
        assertEquals(Model.State.RUNNING, view.session.model.state)
    }

    @Test fun `leaving the foreground blanks the canvas`() {
        drawLoop()
        controller.pause(); controller.stop()
        controller.restart(); controller.start(); controller.resume()
        idle()
        assertEquals(Model.State.BLANK, view.session.model.state)
        assertTrue(view.session.model.balls.isEmpty())
    }

    @Test fun `every collision that passes the gate reaches the sound`() {
        drawLoop()
        var now = System.nanoTime()
        for (f in 0 until 240) {                       // 4 s at 60 fps
            now += 16_666_667L
            view.session.frame(now)
        }
        val b = view.session.model.balls.single()
        // A circle keeps the chord length constant: about 400 ms between hits, so none is gated.
        assertTrue("bounces ${b.collisions}", b.collisions >= 4)
        assertEquals(b.collisions, recording.plays)
    }

    @Test fun `clearing stops the sound`() {
        button.performClick()
        assertEquals(1, recording.stops)
    }

    @Test fun `leaving the foreground stops the sound`() {
        controller.pause(); controller.stop()
        assertEquals(1, recording.stops)
    }

    /** Records what the app would play; the real SoundPool behind it is exercised only on a phone. */
    private class RecordingSound : HitSound {
        var plays = 0
        var stops = 0
        override fun play() { plays++ }
        override fun stop() { stops++ }
        override fun release() {}
    }
}

/** The newest Android: system bars through WindowInsetsController, back through the dispatcher. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h873dp-xxhdpi")
class AppTest : AppScenarios()

/** The oldest supported Android (minSdk 24): legacy systemUiVisibility flags, back through onBackPressed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24], qualifiers = "w393dp-h873dp-xxhdpi")
class AppMinSdkTest : AppScenarios()
