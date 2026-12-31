package io.github.musenwill.pedesis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.Executor
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders the real view hierarchy at a 393 x 873dp screen, so the button, line width, ball
 * and layering can be checked by eye. PNGs go to app/build/reports/frames/app-*.png
 * (and docs/frames through `make frames`). Promote.md 10.2.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h873dp-xhdpi")
class AppFramesTest {
    private lateinit var activity: MainActivity
    private lateinit var view: BallView
    private val button get() = activity.findViewById<ClearButton>(R.id.clear)
    private var now = 1_000_000_000_000L          // synthetic clock, ns

    @Before fun setUp() {
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        view = activity.findViewById(R.id.canvas)
        view.settleExecutor = Executor { it.run() }
        view.clock = { now }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun touch(action: Int, x: Float, y: Float) {
        val ms = now / 1_000_000
        val finger = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val at = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y })
        activity.dispatchTouchEvent(MotionEvent.obtain(ms, ms, action, 1, finger, at, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0))
    }

    private fun dp(v: Float) = v * activity.resources.displayMetrics.density

    /** Runs [frames] frames of [fps] and renders the last one. */
    private fun render(name: String, frames: Int = 1, fps: Int = 60) {
        val decor = activity.window.decorView
        repeat(frames) {
            now += 1_000_000_000L / fps
            val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(bitmap))
            if (it == frames - 1) {
                val file = File("build/reports/frames/app-$name.png")
                file.parentFile.mkdirs()
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                println("frame ${file.path} ${bitmap.width}x${bitmap.height}")
            }
        }
    }

    @Test fun `blank canvas with the button idle and pressed`() {
        render("blank")
        val cx = button.left + button.width / 2f
        val cy = button.top + button.height / 2f
        touch(MotionEvent.ACTION_DOWN, cx, cy)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(150))
        render("pressed", frames = 1)
        touch(MotionEvent.ACTION_UP, cx, cy)
        idle()
    }

    @Test fun `a ball inside a drawn loop after one and two seconds`() {
        val w = view.width.toFloat(); val h = view.height.toFloat()
        val r = dp(150f)
        touch(MotionEvent.ACTION_DOWN, w / 2 + r, h / 2)
        for (i in 1..150) {
            val a = 2 * Math.PI * i / 150
            touch(MotionEvent.ACTION_MOVE, w / 2 + (r * cos(a)).toFloat(), h / 2 + (r * sin(a)).toFloat())
        }
        touch(MotionEvent.ACTION_UP, w / 2 + r, h / 2)
        idle()
        check(view.session.model.state == io.github.musenwill.pedesis.core.Model.State.RUNNING)
        render("running-1s", frames = 60)
        render("running-2s", frames = 60)
        // A failed stroke drawn while the ball runs is ignored: the frame must be unchanged.
        touch(MotionEvent.ACTION_DOWN, 10f, 10f); touch(MotionEvent.ACTION_MOVE, 300f, 300f); touch(MotionEvent.ACTION_UP, 300f, 300f)
        idle()
        render("running-locked", frames = 60)
    }

    @Test fun `a ball in each loop of a figure of eight`() {
        val cx = view.width / 2f; val cy = view.height / 2f; val r = dp(100f)
        touch(MotionEvent.ACTION_DOWN, cx, cy)                                // where the two loops touch
        for (i in 1..120) { val a = Math.PI / 2 + 2 * Math.PI * i / 120; touch(MotionEvent.ACTION_MOVE, cx + (r * cos(a)).toFloat(), cy - r + (r * sin(a)).toFloat()) }
        for (i in 1..120) { val a = 3 * Math.PI / 2 + 2 * Math.PI * i / 120; touch(MotionEvent.ACTION_MOVE, cx + (r * cos(a)).toFloat(), cy + r + (r * sin(a)).toFloat()) }
        touch(MotionEvent.ACTION_UP, cx, cy)
        idle()
        check(view.session.model.balls.size == 2)
        render("two-balls", frames = 30)
    }

    @Test fun `a failed stroke fades under a fresh one`() {
        touch(MotionEvent.ACTION_DOWN, dp(60f), dp(300f))
        for (i in 1..60) touch(MotionEvent.ACTION_MOVE, dp(60f) + dp(6f) * i, dp(300f) + dp(1.5f) * i)
        touch(MotionEvent.ACTION_UP, dp(60f) + dp(6f) * 60, dp(300f) + dp(1.5f) * 60)
        idle()
        check(view.session.model.state == io.github.musenwill.pedesis.core.Model.State.BLANK)
        render("fading-start", frames = 1)
        render("fading-half", frames = 9)                 // 150 ms in: alpha 0.5
        touch(MotionEvent.ACTION_DOWN, dp(60f), dp(600f))
        for (i in 1..40) touch(MotionEvent.ACTION_MOVE, dp(60f) + dp(8f) * i, dp(600f) - dp(4f) * i)
        render("fading-under-new-stroke", frames = 3)
        render("fading-gone", frames = 20)
    }
}
