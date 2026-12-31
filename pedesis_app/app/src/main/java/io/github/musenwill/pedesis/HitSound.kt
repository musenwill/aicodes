package io.github.musenwill.pedesis

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import io.github.musenwill.pedesis.core.HitSound
import java.util.Random

/**
 * Three synthesized variants on a SoundPool (promote.md 8), picked at random, never pitch-shifted.
 * USAGE_GAME maps to the media volume on every mainstream device.
 */
class SoundPoolHitSound(context: Context) : HitSound {
    private val pool = SoundPool.Builder()
        .setMaxStreams(MAX_STREAMS)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val sounds = intArrayOf(R.raw.hit_1, R.raw.hit_2, R.raw.hit_3).map { pool.load(context, it, 1) }

    /** Stream IDs still playing; the pool has only [MAX_STREAMS], so a ring of that size is enough. */
    private val streams = IntArray(MAX_STREAMS)
    private var nextStream = 0
    private val random = Random()

    override fun play() {
        val id = pool.play(sounds[random.nextInt(sounds.size)], 1f, 1f, 1, 0, 1f)
        if (id == 0) return                      // not loaded yet, or no stream free
        streams[nextStream % MAX_STREAMS] = id
        nextStream++
    }

    override fun stop() {
        for (i in streams.indices) {
            if (streams[i] != 0) {
                pool.stop(streams[i])
                streams[i] = 0
            }
        }
    }

    override fun release() = pool.release()

    private companion object {
        /** Concurrent clinks: every ball sounds on its own 50 ms gate (promote.md 8), so several overlap; the number is to be tuned by ear on a phone. */
        const val MAX_STREAMS = 16
    }
}
