package io.github.musenwill.pedesis

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.window.OnBackInvokedDispatcher
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * One full-screen white canvas with the clear button in the corner. Nothing is saved:
 * leaving the foreground blanks everything (promote.md 4.3).
 */
class MainActivity : Activity() {
    private lateinit var canvas: BallView
    private lateinit var button: ClearButton
    private lateinit var sound: SoundPoolHitSound

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sound = SoundPoolHitSound(this)
        canvas = BallView(this).apply {
            id = R.id.canvas
            hitSound = sound
        }
        button = ClearButton(this).apply { id = R.id.clear }

        val root = FrameLayout(this)
        root.addView(canvas, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The button sits 32dp from the physical screen edges, navigation bar or not, and above the canvas.
        root.addView(
            button,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.START or Gravity.BOTTOM
                leftMargin = dp(BUTTON_INSET_DP)
                bottomMargin = dp(BUTTON_INSET_DP)
            }
        )
        setContentView(root)
        button.setOnClickListener { canvas.clear() }

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // API 33+ routes back through the dispatcher instead of onBackPressed(); swallow it there too.
        // The callback lives as long as this window, so it is never unregistered by hand.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { }
        }
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The user may have swiped the system bars out; they hide again once we are back.
        if (hasFocus) hideSystemBars()
    }

    /** Back does nothing at all: neither exits nor clears (promote.md 4.3). Still the path on API < 33. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {}

    override fun onStop() {
        canvas.leaveForeground()
        super.onStop()
    }

    override fun onDestroy() {
        canvas.release()
        super.onDestroy()
    }

    private fun hideSystemBars() {
        val decor = window.decorView
        // The InsetsController that API 30+ goes through only exists once the window is attached
        // (onWindowFocusChanged covers that); the legacy flags below API 30 can be set right away
        // and then hold from the very first frame.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !decor.isAttachedToWindow) return
        val controller = WindowInsetsControllerCompat(window, decor)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        const val BUTTON_INSET_DP = 32f
    }
}
