package app.sachnoi.tts.api

/** Common interface so engines can be swapped without touching UI/player. See OFFLINE_TTS.md §2. */
interface TtsEngine {
    val id: String

    /** Fastest [synthesize] speed that still sounds natural; the player time-stretches beyond it. */
    val maxSpeed: Float get() = DEFAULT_MAX_SPEED

    /** Loads the engine/model for [voice]. Calling it again switches voice. */
    suspend fun init(voice: Voice)

    /**
     * Returns float PCM in [-1, 1] for one sentence. Must be cancellable.
     * [speed] 1 = normal; [pitch] 1 = normal (engines that cannot change pitch ignore it).
     */
    suspend fun synthesize(
        text: String,
        speed: Float,
        pitch: Float = 1f,
    ): PcmAudio

    /** Vietnamese voices this engine can use right now (installed, offline). */
    suspend fun availableVoices(): List<Voice> = emptyList()

    fun release()

    companion object {
        const val DEFAULT_MAX_SPEED = 3f
    }
}

class PcmAudio(
    val samples: FloatArray,
    val sampleRate: Int,
) {
    val durationMs: Long get() = samples.size * 1000L / sampleRate
}

data class Voice(
    val id: String,
    val engineId: String,
    val displayName: String,
    /** BCP-47, e.g. "vi-VN". */
    val language: String,
    /** Model file name inside the voice directory (neural engines only). */
    val modelFile: String? = null,
)
