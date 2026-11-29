package app.sachnoi.audio.cache

import android.content.Context
import android.util.Log
import app.sachnoi.tts.api.PcmAudio
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Synthesized sentences, Opus-encoded, keyed by `hash(text|voiceId|speed|pitch)` (OFFLINE_TTS.md §2):
 * listening again, or listening to a pre-rendered book, needs no synthesis.
 *
 * Total size is capped ([limitBytes]); least recently used sentences go first. Files live in
 * app storage (not cacheDir) so the system does not drop a pre-rendered book on its own.
 */
@Singleton
class AudioCache
    @Inject
    constructor(
        @param:ApplicationContext context: Context,
    ) {
        data class Usage(
            val usedBytes: Long,
            val limitBytes: Long,
            val sentences: Int,
        )

        private val dir = File(context.filesDir, "audio-cache")
        private val prefs = context.getSharedPreferences("audio_cache", Context.MODE_PRIVATE)
        private val lock = Any()
        private var used = -1L
        private var count = 0
        private val _usage = MutableStateFlow(Usage(0, prefs.getLong(KEY_LIMIT, DEFAULT_LIMIT), 0))

        @OptIn(ExperimentalCoroutinesApi::class)
        private val writer = Dispatchers.IO.limitedParallelism(1)

        val enabled: Boolean get() = OpusCodec.isSupported

        /** Refreshed after every write, delete and [refresh]. */
        val usage: StateFlow<Usage> = _usage.asStateFlow()

        var limitBytes: Long
            get() = prefs.getLong(KEY_LIMIT, DEFAULT_LIMIT)
            set(value) {
                prefs.edit().putLong(KEY_LIMIT, value).apply()
                synchronized(lock) { trimLocked() }
            }

        fun key(
            spokenText: String,
            voiceId: String,
            speed: Float,
            pitch: Float,
        ): String {
            val raw = "$VERSION|$voiceId|${"%.2f".format(
                Locale.ROOT,
                speed,
            )}|${"%.2f".format(Locale.ROOT, pitch)}|$spokenText"
            return MessageDigest
                .getInstance("SHA-256")
                .digest(raw.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }

        fun contains(key: String): Boolean = enabled && file(key).isFile

        /** The cached sentence, or null on a miss (a damaged entry is deleted and counts as a miss). */
        suspend fun get(key: String): PcmAudio? {
            if (!enabled) return null
            return withContext(Dispatchers.IO) {
                val f = file(key)
                if (!f.isFile) return@withContext null
                try {
                    OpusCodec.decode(f.readBytes()).also { f.setLastModified(System.currentTimeMillis()) }
                } catch (e: Exception) {
                    Log.w(TAG, "dropping unreadable cache entry", e)
                    remove(f)
                    null
                }
            }
        }

        suspend fun put(
            key: String,
            pcm: PcmAudio,
        ) {
            if (!enabled || pcm.samples.isEmpty()) return
            withContext(writer) {
                val f = file(key)
                if (f.isFile) return@withContext
                val bytes =
                    try {
                        OpusCodec.encode(pcm)
                    } catch (e: Exception) {
                        Log.w(TAG, "could not encode sentence", e)
                        return@withContext
                    }
                f.parentFile?.mkdirs()
                val tmp = File(f.parentFile, "${f.name}.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(f)) {
                    tmp.delete()
                    return@withContext
                }
                synchronized(lock) {
                    scanLocked()
                    used += f.length()
                    count++
                    trimLocked()
                }
            }
        }

        /** True when [extraBytes] more would push out older entries (pre-rendering stops there). */
        fun isNearlyFull(extraBytes: Long = 0): Boolean =
            synchronized(lock) {
                scanLocked()
                used + extraBytes > limitBytes * FULL_FRACTION
            }

        suspend fun refresh() =
            withContext(Dispatchers.IO) {
                synchronized(lock) {
                    used = -1
                    scanLocked()
                }
            }

        suspend fun clear() =
            withContext(writer) {
                synchronized(lock) {
                    dir.deleteRecursively()
                    used = 0
                    count = 0
                    publishLocked()
                }
            }

        private fun file(key: String) = File(dir, "${key.take(2)}/$key.opus")

        private fun remove(f: File) {
            synchronized(lock) {
                val size = f.length()
                if (f.delete() && used >= 0) {
                    used -= size
                    count--
                }
                publishLocked()
            }
        }

        private fun entries(): List<File> =
            dir
                .listFiles()
                .orEmpty()
                .flatMap { it.listFiles().orEmpty().asList() }
                .filter { it.name.endsWith(".opus") }

        private fun scanLocked() {
            if (used >= 0) return
            val all = entries()
            used = all.sumOf { it.length() }
            count = all.size
            publishLocked()
        }

        private fun trimLocked() {
            scanLocked()
            val limit = limitBytes
            if (used > limit) {
                val target = (limit * TRIM_FRACTION).toLong()
                for (f in entries().sortedBy { it.lastModified() }) {
                    if (used <= target) break
                    val size = f.length()
                    if (f.delete()) {
                        used -= size
                        count--
                    }
                }
            }
            publishLocked()
        }

        private fun publishLocked() {
            _usage.value = Usage(used.coerceAtLeast(0), limitBytes, count)
        }

        companion object {
            const val MB = 1024L * 1024
            const val DEFAULT_LIMIT = 500 * MB
            val LIMIT_CHOICES = listOf(200 * MB, 500 * MB, 1024 * MB, 2048 * MB)
            private const val VERSION = "v1"
            private const val KEY_LIMIT = "limit_bytes"
            private const val TRIM_FRACTION = 0.9
            private const val FULL_FRACTION = 0.95
            private const val TAG = "AudioCache"
        }
    }
