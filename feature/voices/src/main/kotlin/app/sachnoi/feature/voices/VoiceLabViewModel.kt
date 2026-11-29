package app.sachnoi.feature.voices

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sachnoi.feature.player.PcmStreamPlayer
import app.sachnoi.text.normalizer.SentenceSplitter
import app.sachnoi.text.normalizer.UnicodeNormalizer
import app.sachnoi.tts.api.PcmAudio
import app.sachnoi.tts.api.Voice
import app.sachnoi.tts.onnx.SherpaPiperEngine
import app.sachnoi.tts.system.SystemTts
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

data class EngineOption(
    val label: String,
    /** null = Android TextToSpeech; otherwise a Piper voice folder name. */
    val piperVoiceId: String?,
)

data class VoiceLabUiState(
    val text: String = DEFAULT_TEXT,
    val options: List<EngineOption> = emptyList(),
    val selected: Int = 0,
    val threads: Int = 2,
    val speed: Float = 1f,
    val running: Boolean = false,
    val status: String = "",
    val loadMs: Long? = null,
    val firstAudioMs: Long? = null,
    val rtf: Double? = null,
    val rssMb: Long? = null,
    val sentenceIndex: Int = -1,
    val sentenceCount: Int = 0,
)

private const val DEFAULT_TEXT =
    "Tối ngày 27/11/2026, đúng 20h30, chuyến tàu SE3 rời ga Hà Nội đi TP.HCM. " +
        "Trên toa số 5 có khoảng 64 hành khách; phần lớn là sinh viên về quê nghỉ lễ. " +
        "Ông Minh, 58 tuổi, GS.TS ngành Vật lý, mở chiếc laptop cũ, kiểm tra email lần cuối rồi tắt Wi-Fi."

/**
 * Phase 0 demo: type text, pick an engine, play; shows load time, latency to first audio,
 * real-time factor and process RAM. Piper playback is a producer/consumer pipeline
 * (prefetch up to [PREFETCH] sentences) — the prototype of the Phase 2 player.
 */
@HiltViewModel
class VoiceLabViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : ViewModel() {
        private val _state = MutableStateFlow(VoiceLabUiState())
        val state: StateFlow<VoiceLabUiState> = _state.asStateFlow()

        private val voicesRoot: File? = context.getExternalFilesDir("voices")
        private val splitter = SentenceSplitter()
        private var piper: SherpaPiperEngine? = null
        private var piperKey: String? = null
        private var systemTts: SystemTts? = null
        private var job: Job? = null

        init {
            refreshVoices()
        }

        fun refreshVoices() {
            val piperVoices =
                voicesRoot
                    ?.listFiles { f ->
                        f.isDirectory && f.listFiles { m -> m.extension == "onnx" }?.isNotEmpty() == true
                    }?.sortedBy { it.name }
                    ?.map { EngineOption("Piper · ${it.name.removePrefix("vits-piper-")}", it.name) }
                    .orEmpty()
            _state.update {
                it.copy(
                    options = listOf(EngineOption("Android TTS (Google, giọng Việt offline)", null)) + piperVoices,
                    status = if (piperVoices.isEmpty()) "Chưa có giọng Piper trong ${voicesRoot?.absolutePath}" else "",
                )
            }
        }

        fun setText(text: String) = _state.update { it.copy(text = text) }

        fun select(index: Int) = _state.update { it.copy(selected = index) }

        fun setThreads(threads: Int) = _state.update { it.copy(threads = threads) }

        fun setSpeed(speed: Float) = _state.update { it.copy(speed = speed) }

        fun stop() {
            job?.cancel()
            systemTts?.stop()
        }

        fun play() {
            stop()
            val s = _state.value
            val option = s.options.getOrNull(s.selected) ?: return
            val sentences =
                s.text
                    .lineSequence()
                    .map { UnicodeNormalizer.normalize(it) }
                    .flatMap { line -> splitter.split(line).map { it.text } }
                    .toList()
            if (sentences.isEmpty()) return
            _state.update {
                it.copy(
                    running = true,
                    status = "",
                    loadMs = null,
                    firstAudioMs = null,
                    rtf = null,
                    sentenceIndex = -1,
                    sentenceCount = sentences.size,
                )
            }
            job =
                viewModelScope.launch {
                    try {
                        if (option.piperVoiceId != null) {
                            playPiper(option.piperVoiceId, s.threads, s.speed, sentences)
                        } else {
                            playSystem(s.speed, sentences)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _state.update { it.copy(status = "Lỗi: ${e.message}") }
                    } finally {
                        _state.update { it.copy(running = false, rssMb = rssMb()) }
                    }
                }
        }

        private suspend fun playPiper(
            voiceId: String,
            threads: Int,
            speed: Float,
            sentences: List<String>,
        ) {
            val root = checkNotNull(voicesRoot)
            val key = "$voiceId@$threads"
            val engine =
                piper?.takeIf { piperKey == key } ?: run {
                    piper?.release()
                    _state.update { it.copy(status = "Đang nạp model…") }
                    val e = SherpaPiperEngine(root, numThreads = threads)
                    val start = System.nanoTime()
                    e.init(
                        Voice(id = voiceId, engineId = SherpaPiperEngine.ID, displayName = voiceId, language = "vi-VN"),
                    )
                    _state.update { it.copy(loadMs = elapsedMs(start), status = "") }
                    piper = e
                    piperKey = key
                    e
                }

            val tapped = System.nanoTime()
            val chunks = Channel<Pair<Int, PcmAudio>>(capacity = PREFETCH)
            val synthMs = AtomicLong()
            val audioMs = AtomicLong()
            // Producer: synthesize ahead while the previous sentence is playing.
            val producer =
                viewModelScope.launch(Dispatchers.Default) {
                    sentences.forEachIndexed { i, sentence ->
                        val start = System.nanoTime()
                        val pcm =
                            engine.synthesize(
                                app.sachnoi.text.normalizer.VietnameseNormalizer
                                    .normalize(sentence),
                                speed,
                            )
                        synthMs.addAndGet(elapsedMs(start))
                        audioMs.addAndGet(pcm.durationMs)
                        chunks.send(i to pcm)
                    }
                    chunks.close()
                }
            // Consumer: write PCM to AudioTrack in order.
            withContext(Dispatchers.IO) {
                var player: PcmStreamPlayer? = null
                try {
                    for ((i, pcm) in chunks) {
                        val p = player ?: PcmStreamPlayer(pcm.sampleRate).also { player = it }
                        if (i == 0) _state.update { it.copy(firstAudioMs = elapsedMs(tapped)) }
                        _state.update {
                            it.copy(
                                sentenceIndex = i,
                                rtf = audioMs.get().takeIf { it > 0 }?.let { synthMs.get().toDouble() / it },
                                rssMb = rssMb(),
                            )
                        }
                        p.write(pcm)
                        p.writeSilence(SENTENCE_GAP_MS)
                    }
                } finally {
                    producer.cancel()
                    player?.release()
                }
            }
        }

        private suspend fun playSystem(
            speed: Float,
            sentences: List<String>,
        ) {
            val tts = systemTts ?: SystemTts(context).also { systemTts = it }
            val start = System.nanoTime()
            check(tts.init()) { "Không khởi tạo được Android TTS" }
            _state.update {
                it.copy(
                    loadMs = elapsedMs(start),
                    status = "engine=${tts.enginePackage} giọng=${tts.currentVoiceName()}",
                )
            }
            tts.setSpeechRate(speed)
            val done = kotlinx.coroutines.CompletableDeferred<Unit>()
            val tapped = System.nanoTime()
            tts.listener =
                object : SystemTts.Listener {
                    override fun onStart(utteranceId: String) {
                        val i = utteranceId.toInt()
                        _state.update {
                            it.copy(
                                sentenceIndex = i,
                                firstAudioMs = it.firstAudioMs ?: elapsedMs(tapped),
                                rssMb = rssMb(),
                            )
                        }
                    }

                    override fun onDone(utteranceId: String) {
                        if (utteranceId.toInt() == sentences.lastIndex) done.complete(Unit)
                    }

                    override fun onError(
                        utteranceId: String,
                        errorCode: Int,
                    ) = onDone(utteranceId)
                }
            tts.speak(sentences.mapIndexed { i, text -> i.toString() to text }, flush = true)
            try {
                done.await()
            } finally {
                tts.stop()
            }
        }

        private fun rssMb(): Long =
            File("/proc/self/status")
                .readLines()
                .firstOrNull { it.startsWith("VmRSS:") }
                ?.filter { it.isDigit() }
                ?.toLong()
                ?.div(1024) ?: 0

        private fun elapsedMs(startNanos: Long) = (System.nanoTime() - startNanos) / 1_000_000

        override fun onCleared() {
            job?.cancel()
            piper?.release()
            systemTts?.shutdown()
        }

        private companion object {
            const val PREFETCH = 4
            const val SENTENCE_GAP_MS = 250
        }
    }
