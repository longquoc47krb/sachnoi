package app.sachnoi.poc

import android.content.Context
import android.os.BatteryManager
import android.os.PowerManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.sachnoi.text.normalizer.SentenceSplitter
import app.sachnoi.text.normalizer.UnicodeNormalizer
import app.sachnoi.tts.api.PcmAudio
import app.sachnoi.tts.api.Voice
import app.sachnoi.tts.onnx.SherpaPiperEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.DataOutputStream
import java.io.File
import kotlin.math.roundToInt

/**
 * Benchmarks every Piper voice found in /sdcard/Android/data/app.sachnoi/files/voices/<id>/
 * (extracted sherpa-onnx `vits-piper-*` archives). Writes reports/piper.txt and one WAV per
 * voice with the whole sample text for listening tests.
 *
 *   adb shell am instrument -w -e class app.sachnoi.poc.PiperBenchmarkTest \
 *       app.sachnoi.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class PiperBenchmarkTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val reports: File get() = File(context.getExternalFilesDir(null), "reports").apply { mkdirs() }

    @Test
    fun benchmarkPiperVoices() {
        // getExternalFilesDir creates the folder as the app, so adb-pushed zips in it are readable.
        val root = checkNotNull(context.getExternalFilesDir("voices"))
        unzipPushedVoices(root)
        val voices =
            root.listFiles { f ->
                f.isDirectory &&
                    f.listFiles { m -> m.extension == "onnx" }?.isNotEmpty() == true
            }
        assumeTrue("no voices in $root", !voices.isNullOrEmpty())

        // Keep the process in the foreground: ColorOS throttles/freezes background processes,
        // which makes RTF numbers meaningless.
        val launch =
            checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        InstrumentationRegistry.getInstrumentation().startActivitySync(launch)

        val sentences = sampleSentences()
        val out = StringBuilder()
        out.appendLine(
            "device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, cores=${Runtime.getRuntime().availableProcessors()}",
        )
        out.appendLine("battery=${battery()}% charging=${charging()} thermal=${thermal()} (app in foreground)")
        out.appendLine("sample: ${sentences.size} sentences, ${sentences.sumOf { it.length }} chars")
        out.appendLine()
        out.appendLine(
            "%-40s %3s %7s %7s %6s %6s %8s %8s %6s %6s".format(
                "voice",
                "thr",
                "loadMs",
                "rssMB",
                "1stMs",
                "72chMs",
                "synthMs",
                "audioMs",
                "RTF",
                "p95RTF",
            ),
        )

        // ColorOS kills long-running background instrumentation ("nirvana"), so the host script
        // runs one voice/thread combination per invocation: -e voice <dir> -e threads <n>.
        val args = InstrumentationRegistry.getArguments()
        val onlyVoice = args.getString("voice")
        val onlyThreads = args.getString("threads")?.toInt()
        for (dir in voices!!.sortedBy { it.name }.filter { onlyVoice == null || it.name == onlyVoice }) {
            val threadOptions =
                onlyThreads?.let { listOf(it) } ?: if (dir.name.contains("vais1000")) listOf(1, 2, 4) else listOf(2)
            val speakerCount = if (args.getString("speakers") == "all") maxOf(1, SherpaPiperEngine.speakers(dir).size) else 1
            for (sid in 0 until speakerCount) {
                val voiceId = if (speakerCount > 1) "${dir.name}#$sid" else dir.name
                for (threads in threadOptions) {
                    val line = runCatching { benchmark(root, voiceId, threads, sentences, writeWav = threads == 2) }
                    val text = line.getOrElse { "%-40s %3d ERROR %s".format(voiceId.take(40), threads, it.message) }
                    out.appendLine(text)
                    File(reports, "piper-rows.txt").appendText(text + System.lineSeparator())
                }
            }
        }
        out.appendLine()
        out.appendLine("after: battery=${battery()}% thermal=${thermal()}")
        File(reports, "piper.txt").writeText(out.toString())
    }

    private fun benchmark(
        root: File,
        voiceId: String,
        threads: Int,
        sentences: List<String>,
        writeWav: Boolean,
    ): String =
        runBlocking {
            val engine = SherpaPiperEngine(root, numThreads = threads)
            System.gc()
            val rssBefore = rssKb()
            val loadStart = System.nanoTime()
            engine.init(Voice(id = voiceId, engineId = SherpaPiperEngine.ID, displayName = voiceId, language = "vi-VN"))
            val loadMs = ms(loadStart)

            val clips = mutableListOf<PcmAudio>()
            val rtfs = mutableListOf<Double>()
            var firstMs = 0L
            var typicalMs = 0L
            var synthMs = 0L
            var audioMs = 0L
            sentences.forEachIndexed { i, sentence ->
                val start = System.nanoTime()
                val pcm = engine.synthesize(sentence, speed = 1f)
                val took = ms(start)
                if (i == 0) firstMs = took
                if (i == TYPICAL_SENTENCE) typicalMs = took
                synthMs += took
                audioMs += pcm.durationMs
                if (pcm.durationMs > 0) rtfs += took.toDouble() / pcm.durationMs
                if (writeWav) clips += pcm
            }
            val rssMb = (rssKb() - rssBefore) / 1024.0
            engine.release()
            if (writeWav && clips.isNotEmpty()) writeWav(File(reports, "piper-wav/${voiceId.replace('#', '_')}.wav"), clips, sentences)
            val p95 = rtfs.sorted().let { it[((it.size - 1) * 0.95).roundToInt()] }
            "%-40s %3d %7d %7.0f %6d %6d %8d %8d %6.3f %6.3f".format(
                voiceId.take(40),
                threads,
                loadMs,
                rssMb,
                firstMs,
                typicalMs,
                synthMs,
                audioMs,
                synthMs.toDouble() / audioMs,
                p95,
            )
        }

    /** adb-created folders are not readable by the app, so voices are pushed as zips and extracted here. */
    private fun unzipPushedVoices(root: File) {
        root.listFiles { f -> f.extension == "zip" }?.forEach { zip ->
            val target = File(root, zip.nameWithoutExtension)
            if (target.isDirectory) return@forEach
            java.util.zip.ZipFile(zip).use { z ->
                for (entry in z.entries()) {
                    val out = File(root, entry.name)
                    require(out.canonicalPath.startsWith(root.canonicalPath)) { "bad zip entry ${entry.name}" }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        z.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                    }
                }
            }
            zip.delete()
        }
    }

    private fun sampleSentences(): List<String> {
        val name = InstrumentationRegistry.getArguments().getString("sample") ?: "tts-sample-vi.txt"
        val file = File(context.getExternalFilesDir(null), name)
        val text = if (file.exists()) file.readText() else "Chương XIV.\nTối ngày 27/11/2026, đúng 20h30, tàu rời ga."
        val splitter = SentenceSplitter()
        return text
            .lineSequence()
            .map {
                app.sachnoi.text.normalizer.VietnameseNormalizer
                    .normalize(UnicodeNormalizer.normalize(it))
            }.flatMap { line -> splitter.split(line).map { it.text } }
            .toList()
    }

    /** 16-bit mono WAV with 250 ms of silence between sentences. */
    private fun writeWav(
        file: File,
        clips: List<PcmAudio>,
        sentences: List<String>,
    ) {
        file.parentFile?.mkdirs()
        var at = 0.0
        File(file.path.removeSuffix(".wav") + ".txt").writeText(
            clips.mapIndexed { i, c ->
                "%.2f\t%.2f\t%s".format(at, c.samples.size / c.sampleRate.toDouble(), sentences[i]).also {
                    at += c.samples.size / c.sampleRate.toDouble() + 0.25
                }
            }.joinToString("\n"),
        )
        val rate = clips.first().sampleRate
        val gap = rate / 4
        val totalSamples = clips.sumOf { it.samples.size } + gap * clips.size
        DataOutputStream(file.outputStream().buffered()).use { out ->
            fun le32(v: Int) = out.writeInt(Integer.reverseBytes(v))

            fun le16(v: Int) =
                out.writeShort(
                    java.lang.Short
                        .reverseBytes(v.toShort())
                        .toInt(),
                )
            out.writeBytes("RIFF")
            le32(36 + totalSamples * 2)
            out.writeBytes("WAVEfmt ")
            le32(16)
            le16(1)
            le16(1)
            le32(rate)
            le32(rate * 2)
            le16(2)
            le16(16)
            out.writeBytes("data")
            le32(totalSamples * 2)
            for (clip in clips) {
                for (s in clip.samples) le16((s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt())
                repeat(gap) { le16(0) }
            }
        }
    }

    private fun rssKb(): Long =
        File("/proc/self/status")
            .readLines()
            .firstOrNull { it.startsWith("VmRSS:") }
            ?.filter { it.isDigit() }
            ?.toLong() ?: 0

    private fun ms(startNanos: Long) = (System.nanoTime() - startNanos) / 1_000_000

    private fun battery() =
        (
            context.getSystemService(
                Context.BATTERY_SERVICE,
            ) as BatteryManager
        ).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    private fun charging() = (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).isCharging

    private fun thermal() = (context.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus

    private companion object {
        /** "Tối ngày 27/11/2026, đúng 20h30, chuyến tàu SE3 rời ga Hà Nội đi TP.HCM." — 72 chars. */
        const val TYPICAL_SENTENCE = 2
    }
}
