package app.sachnoi.poc

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.sachnoi.feature.reader.BookCorpusScanner
import app.sachnoi.text.normalizer.SentenceSplitter
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Phase 0 probes, run on a real device without UI:
 *
 *   ./gradlew :app:installDebug :app:installDebugAndroidTest
 *   adb shell am instrument -w -e class app.sachnoi.poc.PocProbeTest \
 *       app.sachnoi.test/androidx.test.runner.AndroidJUnitRunner
 *   adb pull /sdcard/Android/data/app.sachnoi/files/reports/
 *
 * Books go to /sdcard/Android/data/app.sachnoi/files/books (see testdata/README.md);
 * the TTS sample to .../files/tts-sample-vi.txt.
 */
@RunWith(AndroidJUnit4::class)
class PocProbeTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val reports: File get() = File(context.getExternalFilesDir(null), "reports").apply { mkdirs() }

    @Test
    fun scanTestBooks() {
        val scanner = BookCorpusScanner(context)
        assumeTrue("no test books in ${scanner.testDir}", scanner.testFiles().isNotEmpty())
        val report = runBlocking { scanner.scan(sampleSentences = 6) }
        File(reports, "scan.txt").writeText(report)
    }

    /** Quick check of PDF cleaning (headers/footers, page numbers, joins); short enough for ColorOS. */
    @Test
    fun pdfCleaning() {
        val scanner = BookCorpusScanner(context)
        val pdfs = scanner.testFiles().filter { it.extension == "pdf" && it.name.take(2) in setOf("01", "02", "04") }
        assumeTrue(pdfs.isNotEmpty())
        val out = StringBuilder()
        runBlocking {
            for (file in pdfs) {
                scanner.parserFor(file).open(file).use { book ->
                    val text = book.chapterText(0)
                    val lines = text.lines()
                    out.appendLine("## ${file.name}: ${lines.size} paragraphs, ${text.length} chars")
                    out.appendLine(
                        "header lines left: " + lines.count { it.trim().equals("TẮT ĐÈN", ignoreCase = true) },
                    )
                    out.appendLine("footer lines left: " + lines.count { it.contains("bản thử nghiệm") })
                    lines.take(6).forEach { out.appendLine("- " + it.take(160)) }
                }
            }
        }
        File(reports, "pdf-cleaning.txt").writeText(out.toString())
    }

    @Test
    fun androidTtsVietnamese() {
        val out = StringBuilder()
        val ready = CountDownLatch(1)
        val probe = TextToSpeech(context) { ready.countDown() }
        ready.await(20, TimeUnit.SECONDS)
        val engines = listOf(probe.defaultEngine) + probe.engines.map { it.name }.filter { it != probe.defaultEngine }
        probe.shutdown()
        out.appendLine("installed engines (default first): $engines")
        try {
            engines.forEach { pkg ->
                out.appendLine()
                out.appendLine("=".repeat(20) + " $pkg " + "=".repeat(20))
                probeEngine(pkg, out)
            }
        } finally {
            File(reports, "android-tts.txt").writeText(out.toString())
        }
    }

    private fun probeEngine(
        pkg: String,
        out: StringBuilder,
    ) {
        val ready = CountDownLatch(1)
        var status = TextToSpeech.ERROR
        val tts =
            TextToSpeech(
                context,
                { s ->
                    status = s
                    ready.countDown()
                },
                pkg,
            )
        try {
            check(ready.await(20, TimeUnit.SECONDS)) { "TTS init timeout" }
            out.appendLine("init status $status")
            val vi = Locale.forLanguageTag("vi-VN")
            out.appendLine(
                "isLanguageAvailable(vi-VN): ${tts.isLanguageAvailable(
                    vi,
                )} (0..2 = available, -1 missing data, -2 not supported)",
            )
            val viVoices = tts.voices.orEmpty().filter { it.locale.language == "vi" }
            viVoices.sortedBy { it.name }.forEach {
                out.appendLine(
                    "voice ${it.name} quality=${it.quality} latency=${it.latency} " +
                        "network=${it.isNetworkConnectionRequired} features=${it.features}",
                )
            }
            tts.language = vi
            viVoices
                .filter {
                    !it.isNetworkConnectionRequired &&
                        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
                }.maxWithOrNull(compareBy({ it.name.endsWith("-local") }, { it.quality }))
                ?.let { tts.voice = it }
            out.appendLine("selected voice: ${tts.voice?.name}")
            if (tts.isLanguageAvailable(vi) < TextToSpeech.LANG_AVAILABLE) {
                out.appendLine("-> no Vietnamese, skipping benchmark")
                return
            }

            val sampleFile = File(context.getExternalFilesDir(null), "tts-sample-vi.txt")
            val sample =
                if (sampleFile.exists()) {
                    sampleFile.readText()
                } else {
                    "Tối ngày 27/11/2026, đúng 20h30, chuyến tàu SE3 rời ga Hà Nội đi TP.HCM. Trên toa có 64 hành khách."
                }
            val sentences =
                sample
                    .lineSequence()
                    .flatMap { SentenceSplitter().split(it).map { s -> s.text } }
                    .toList()
            out.appendLine()
            out.appendLine("%-4s %6s %8s %8s %6s  %s".format("#", "chars", "synthMs", "audioMs", "RTF", "sentence"))
            var totalSynth = 0L
            var totalAudio = 0L
            val wavDir = File(reports, "android-tts-wav/$pkg").apply { mkdirs() }
            sentences.forEachIndexed { i, sentence ->
                val wav = File(wavDir, "%02d.wav".format(i))
                val done = CountDownLatch(1)
                var error: Int? = null
                tts.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String) = Unit

                        override fun onDone(utteranceId: String) = done.countDown()

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String) {
                            error = TextToSpeech.ERROR
                            done.countDown()
                        }

                        override fun onError(
                            utteranceId: String,
                            errorCode: Int,
                        ) {
                            error = errorCode
                            done.countDown()
                        }
                    },
                )
                val start = System.nanoTime()
                tts.synthesizeToFile(sentence, null, wav, "u$i")
                val finished = done.await(60, TimeUnit.SECONDS)
                val synthMs = (System.nanoTime() - start) / 1_000_000
                val audioMs = if (finished && error == null) wavDurationMs(wav) else -1
                if (audioMs > 0) {
                    totalSynth += synthMs
                    totalAudio += audioMs
                }
                val rtf = if (audioMs > 0) "%.3f".format(synthMs.toDouble() / audioMs) else "ERR${error ?: "timeout"}"
                out.appendLine(
                    "%-4d %6d %8d %8d %6s  %s".format(i, sentence.length, synthMs, audioMs, rtf, sentence.take(60)),
                )
            }
            if (totalAudio > 0) {
                out.appendLine()
                out.appendLine(
                    "TOTAL synth=${totalSynth}ms audio=${totalAudio}ms RTF=${"%.3f".format(
                        totalSynth.toDouble() / totalAudio,
                    )}",
                )
            }
        } finally {
            tts.shutdown()
        }
    }

    /** Reads sample rate, channels and bits from the RIFF header; data size from the file length. */
    private fun wavDurationMs(file: File): Long {
        if (!file.exists() || file.length() < 44) return -1
        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(44).also { raf.readFully(it) }

            fun le(
                off: Int,
                n: Int,
            ) = (0 until n).fold(0L) { acc, k -> acc or ((header[off + k].toLong() and 0xFF) shl (8 * k)) }
            val channels = le(22, 2)
            val sampleRate = le(24, 4)
            val bits = le(34, 2)
            val bytesPerSecond = sampleRate * channels * bits / 8
            return if (bytesPerSecond > 0) (file.length() - 44) * 1000 / bytesPerSecond else -1
        }
    }
}
