package io.github.musenwill.pedesis.core

/**
 * The collision sound, as the logic sees it: play one hit, stop everything at once,
 * let go of the hardware. The Android layer provides the SoundPool behind it.
 */
interface HitSound {
    fun play()
    fun stop()
    fun release()

    object None : HitSound {
        override fun play() {}
        override fun stop() {}
        override fun release() {}
    }
}
