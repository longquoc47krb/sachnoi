package app.sachnoi.feature.player

import android.content.Context
import app.sachnoi.tts.api.TtsEngine
import app.sachnoi.tts.onnx.SherpaPiperEngine
import app.sachnoi.tts.system.SystemTtsEngine
import java.io.File

/** Maps a saved voice id to its engine: "piper:<dir>" → Piper (sherpa-onnx), anything else → Android TTS. */
object Engines {
    fun voicesDir(context: Context): File =
        checkNotNull(context.getExternalFilesDir("voices")) { "no external files dir" }

    fun engineIdOf(voiceId: String): String =
        if (voiceId.startsWith(SherpaPiperEngine.VOICE_PREFIX)) SherpaPiperEngine.ID else SystemTtsEngine.ID

    fun create(
        context: Context,
        voiceId: String,
        tuning: PiperTuning = PiperTuning.DEFAULT,
    ): TtsEngine =
        when (engineIdOf(voiceId)) {
            SherpaPiperEngine.ID ->
                SherpaPiperEngine(
                    voicesDir(context),
                    noiseScale = tuning.noiseScale,
                    noiseScaleW = tuning.noiseScaleW,
                )
            else -> SystemTtsEngine(context)
        }
}
