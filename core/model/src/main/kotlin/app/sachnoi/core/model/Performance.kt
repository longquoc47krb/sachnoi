package app.sachnoi.core.model

/** How hard the app works on this phone. [AUTO] picks one from the phone's RAM, free storage and cores. */
enum class PerformanceMode(
    val label: String,
    val description: String,
) {
    AUTO("Tự động", "App chọn theo RAM, dung lượng trống và số nhân CPU của máy."),
    LITE("Nhẹ", "Máy yếu hoặc ít dung lượng: dùng ít RAM, CPU và bộ nhớ nhất."),
    BALANCED("Cân bằng", "Máy tầm trung: đủ tính năng, vẫn tiết kiệm."),
    FULL("Đầy đủ", "Máy mạnh, nhiều dung lượng: bật mọi tính năng, đọc mượt nhất."),
    ;

    companion object {
        fun of(name: String?): PerformanceMode = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/** What the phone has, as far as the app cares. */
data class DeviceSpecs(
    val ramGb: Double,
    val cores: Int,
    val freeStorageBytes: Long,
)

/** The settings a [PerformanceMode] stands for (see [PerformanceProfile.of]). */
data class PerformanceProfile(
    val mode: PerformanceMode,
    /** Sentences the voice prepares ahead of the one being heard. */
    val prefetch: Int,
    /** Threads the Piper voice computes with. */
    val threads: Int,
    /** Room for sentences already read (heard again or pre-rendered without computing). */
    val audioCacheBytes: Long,
    /** Chapters kept split into sentences in memory. */
    val chapterCache: Int,
    /** Highest expressiveness level used (0–3): higher levels voice parts of a sentence separately. */
    val maxExpressiveness: Int,
    /** Pauses inside a sentence (at commas) cost one extra voice call per clause. */
    val innerPauses: Boolean,
    /** "Tải trước audio" writes hundreds of MB; off when storage is short. */
    val prerender: Boolean,
    /** Scans at app start (library, voices) and the foreign-word scan of an opened book. */
    val backgroundScans: Boolean,
) {
    companion object {
        private const val MB = 1024L * 1024
        private const val GB = 1024 * MB

        /** The weakest tier that fits [specs]: low RAM or little storage makes it [PerformanceMode.LITE]. */
        fun detect(specs: DeviceSpecs): PerformanceMode =
            when {
                specs.ramGb < LITE_RAM_GB ||
                    specs.freeStorageBytes < LITE_STORAGE_GB * GB ||
                    specs.cores <= LITE_CORES ->
                    PerformanceMode.LITE
                specs.ramGb >= FULL_RAM_GB &&
                    specs.freeStorageBytes >= FULL_STORAGE_GB * GB &&
                    specs.cores >= FULL_CORES ->
                    PerformanceMode.FULL
                else -> PerformanceMode.BALANCED
            }

        /** The profile of [mode] on a phone like [specs] ([PerformanceMode.AUTO] is resolved by [detect]). */
        fun of(
            mode: PerformanceMode,
            specs: DeviceSpecs,
        ): PerformanceProfile {
            val level = if (mode == PerformanceMode.AUTO) detect(specs) else mode
            return when (level) {
                PerformanceMode.LITE ->
                    PerformanceProfile(
                        mode = level,
                        prefetch = 2,
                        threads = 2.coerceAtMost(specs.cores.coerceAtLeast(1)),
                        audioCacheBytes = 150 * MB,
                        chapterCache = 2,
                        maxExpressiveness = 1,
                        innerPauses = false,
                        prerender = false,
                        backgroundScans = false,
                    )
                PerformanceMode.FULL ->
                    PerformanceProfile(
                        mode = level,
                        prefetch = 6,
                        threads = (specs.cores / 2).coerceIn(2, 4),
                        audioCacheBytes = 2 * GB,
                        chapterCache = 12,
                        maxExpressiveness = 3,
                        innerPauses = true,
                        prerender = true,
                        backgroundScans = true,
                    )
                else ->
                    PerformanceProfile(
                        mode = PerformanceMode.BALANCED,
                        prefetch = 4,
                        threads = 2.coerceAtMost(specs.cores.coerceAtLeast(1)),
                        audioCacheBytes = 500 * MB,
                        chapterCache = 6,
                        maxExpressiveness = 3,
                        innerPauses = true,
                        prerender = true,
                        backgroundScans = true,
                    )
            }
        }

        private const val LITE_RAM_GB = 4.5
        private const val LITE_STORAGE_GB = 6L
        private const val LITE_CORES = 4
        private const val FULL_RAM_GB = 7.0
        private const val FULL_STORAGE_GB = 24L
        private const val FULL_CORES = 6
    }
}
