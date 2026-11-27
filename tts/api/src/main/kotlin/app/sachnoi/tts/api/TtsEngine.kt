package app.sachnoi.tts.api

/** Common interface so engines can be swapped without touching UI/player. See OFFLINE_TTS.md §2. */
interface TtsEngine {
    val id: String

    suspend fun init(voice: Voice)

    /** Returns float PCM in [-1, 1] for one sentence. Must be cancellable. */
    suspend fun synthesize(
        text: String,
        speed: Float,
    ): PcmAudio

    fun release()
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
