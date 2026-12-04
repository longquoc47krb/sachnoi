package app.sachnoi.feature.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/**
 * The sound of a page turning. A [SoundPool] plays it on its own: it never takes audio focus, so
 * the narration being read goes on without a pause or a duck.
 */
internal class PageTurnSound(
    context: Context,
) {
    private val pool =
        SoundPool
            .Builder()
            .setMaxStreams(2)
            .setAudioAttributes(
                AudioAttributes
                    .Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            ).build()
    private val soundId = pool.load(context, R.raw.page_turn, 1)

    @Volatile private var ready = false

    init {
        pool.setOnLoadCompleteListener { _, id, status -> if (id == soundId) ready = status == 0 }
    }

    fun play() {
        if (ready) pool.play(soundId, VOLUME, VOLUME, 1, 0, 1f)
    }

    fun release() = pool.release()

    private companion object {
        const val VOLUME = 0.6f
    }
}
