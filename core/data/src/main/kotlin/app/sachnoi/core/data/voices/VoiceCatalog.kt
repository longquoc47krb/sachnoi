package app.sachnoi.core.data.voices

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One file of a downloadable voice, pinned by size and SHA-256. */
data class RemoteFile(
    val name: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
)

/** A neural voice the user can download (ADR 0002 / 0003). */
data class VoicePackage(
    /** Saved as the playback voice id: "piper:<dirName>". */
    val voiceId: String,
    /** Folder under the app's voices directory. */
    val dirName: String,
    val displayName: String,
    val description: String,
    val files: List<RemoteFile>,
    val minRamGb: Int,
    val recommendedCores: Int,
    val license: String,
    val commercialUse: Boolean,
) {
    val totalBytes: Long get() = files.sumOf { it.sizeBytes }
}

/**
 * Voices offered for download: the one built into the app, plus the voice packs of the online catalog
 * ([VoiceCatalogSync]) once it has been read; the last catalog read is kept on the phone, so packs stay
 * listed without a network. Only voices that work with the app's own phonemizer (no espeak-ng) are listed.
 */
object VoiceCatalog {
    private const val HF = "https://huggingface.co/csukuangfj/vits-piper-vi_VN-vais1000-medium/resolve/main"

    val VAIS1000_MEDIUM =
        VoicePackage(
            voiceId = "piper:vits-piper-vi_VN-vais1000-medium",
            dirName = "vits-piper-vi_VN-vais1000-medium",
            displayName = "Piper · VAIS-1000 (giọng Bắc)",
            description =
                "Giọng neural chạy hoàn toàn trên máy, tự nhiên hơn giọng hệ thống. " +
                    "Một người đọc, giọng miền Bắc.",
            files =
                listOf(
                    RemoteFile(
                        name = "vi_VN-vais1000-medium.onnx",
                        url = "$HF/vi_VN-vais1000-medium.onnx",
                        sizeBytes = 63_201_425,
                        sha256 = "7264e130a2f2e62c2dd586e3790ba054b669f9f72a2bdb2c0d60207136611576",
                    ),
                    RemoteFile(
                        name = "tokens.txt",
                        url = "$HF/tokens.txt",
                        sizeBytes = 921,
                        sha256 = "87c8ef66eae5473ed0cc0366b3964c736ca6c5f676c979522ea31234e47430b9",
                    ),
                ),
            minRamGb = 4,
            recommendedCores = 6,
            license = "Dữ liệu VAIS-1000 và Hi-Fi TTS, giấy phép CC BY 4.0",
            commercialUse = true,
        )

    /** What the app lists when no catalog was ever downloaded. */
    val builtIn: List<VoicePackage> = listOf(VAIS1000_MEDIUM)

    private val _packs = MutableStateFlow(builtIn)

    /** Every voice that can be downloaded; changes when the online catalog is read. */
    val packs: StateFlow<List<VoicePackage>> = _packs.asStateFlow()

    val all: List<VoicePackage> get() = _packs.value

    fun byId(voiceId: String): VoicePackage? = all.firstOrNull { it.voiceId == voiceId }

    /** Uses the voices of an online catalog: they win over a built-in voice of the same id. */
    internal fun use(remote: List<VoicePackage>) {
        val ids = remote.map { it.voiceId }.toSet()
        _packs.value = builtIn.filter { it.voiceId !in ids } + remote
    }
}
