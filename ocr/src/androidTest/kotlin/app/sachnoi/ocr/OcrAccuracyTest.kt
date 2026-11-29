package app.sachnoi.ocr

import android.os.Bundle
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.sachnoi.parser.api.PagedBook
import app.sachnoi.parser.pdf.PdfParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.text.Normalizer

/**
 * Character error rate of Tesseract on "clean scans": pages of a text PDF rendered to images,
 * compared with the PDF's own text layer. Phase 3 target: CER < 5 %.
 */
@RunWith(AndroidJUnit4::class)
class OcrAccuracyTest {
    @get:Rule
    val foreground = ActivityScenarioRule(KeepForegroundActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val testContext = instrumentation.context

    private fun report(text: String) = instrumentation.sendStatus(0, Bundle().apply { putString("report", text) })

    private fun asset(name: String): File? =
        runCatching {
            val out = File(context.cacheDir, name)
            testContext.assets.open(name).use { input -> out.outputStream().use { input.copyTo(it) } }
            out
        }.getOrNull()

    private fun normalize(s: String): String =
        Normalizer
            .normalize(s, Normalizer.Form.NFC)
            .replace(' ', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun levenshtein(
        a: String,
        b: String,
    ): Int {
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev
            prev = cur
            cur = t
        }
        return prev[b.length]
    }

    @Test
    fun cleanScanCharacterErrorRate() =
        runBlocking {
            val pdf = asset("01-tatden-vi-text.pdf")
            assumeTrue("test PDF not packaged", pdf != null)
            report("step: asset copied ${pdf?.length()}")
            val data = OcrLanguageData(context)
            val pages = listOf(3, 10, 40)
            val truth =
                (PdfParser(context).open(pdf!!) as PagedBook).let { book ->
                    report("step: pdf opened")
                    pages.associateWith { normalize(book.pageText(it)) }
                }
            report("step: truth ${truth.values.sumOf { it.length }} chars")
            val results = StringBuilder()
            var accurateCer = 1.0
            for (model in OcrModel.entries) {
                data.download(model)
                report("step: $model data ready")
                TesseractOcr(data.dataPath(model)).use { ocr ->
                    report("step: $model tesseract ready")
                    PdfPageRenderer(pdf).use { renderer ->
                        var errors = 0
                        var chars = 0
                        var millis = 0L
                        for (p in pages) {
                            val bitmap = renderer.render(p)
                            report("step: $model page $p rendered ${bitmap.width}x${bitmap.height}")
                            val t0 = System.currentTimeMillis()
                            val text = normalize(ocr.recognize(bitmap))
                            millis += System.currentTimeMillis() - t0
                            bitmap.recycle()
                            errors += levenshtein(text, truth.getValue(p))
                            chars += truth.getValue(p).length
                            if (p == pages.first()) results.append("$model sample: ${text.take(160)}\n")
                        }
                        val cer = errors.toDouble() / chars
                        if (model == OcrModel.ACCURATE) accurateCer = cer
                        results.append("$model: CER %.2f%%, %d ms/page\n".format(cer * 100, millis / pages.size))
                    }
                }
            }
            results.append("truth sample: ${truth.getValue(pages.first()).take(160)}\n")
            report(results.toString())
            assertTrue("CER too high:\n$results", accurateCer < 0.05)
        }

    /** The 1915 scan against a hand transcription of page 13: model × preprocessing × resolution. */
    @Test
    fun oldScanVariants() =
        runBlocking {
            val pdf = asset("03-phepvesinh-vi-scan.pdf")
            assumeTrue("scan PDF not packaged", pdf != null)
            val truth =
                normalize(
                    testContext.assets
                        .open("03-phepvesinh-p13.txt")
                        .bufferedReader()
                        .readText(),
                )
            val data = OcrLanguageData(context)
            val results = StringBuilder()
            for (model in listOf(OcrModel.FAST, OcrModel.ACCURATE)) {
                data.download(model)
                TesseractOcr(data.dataPath(model)).use { ocr ->
                    PdfPageRenderer(pdf!!).use { renderer ->
                        for (dpi in listOf(300)) {
                            val page = renderer.render(12, dpi = dpi)
                            for (pre in listOf(false)) {
                                val t0 = System.currentTimeMillis()
                                val text = normalize(ocr.recognize(page))
                                val ms = System.currentTimeMillis() - t0
                                val cer = levenshtein(text, truth).toDouble() / truth.length
                                results.append("$model dpi=$dpi pre=$pre: CER %.1f%% in $ms ms; ".format(cer * 100))
                                report(
                                    "$model dpi=$dpi pre=$pre: CER %.1f%% in $ms ms | ".format(cer * 100) +
                                        text.take(200),
                                )
                            }
                            page.recycle()
                        }
                    }
                }
            }
            report(results.toString())
        }

    @Test
    fun oldScanSample() =
        runBlocking {
            val pdf = asset("03-phepvesinh-vi-scan.pdf")
            assumeTrue("scan PDF not packaged", pdf != null)
            val data = OcrLanguageData(context)
            data.download(OcrModel.ACCURATE)
            TesseractOcr(data.dataPath(OcrModel.ACCURATE)).use { ocr ->
                PdfPageRenderer(pdf!!).use { renderer ->
                    var text = ""
                    for (page in listOf(12, 18, 25)) {
                        val bitmap = renderer.render(page)
                        val t0 = System.currentTimeMillis()
                        text = ocr.recognize(bitmap)
                        val millis = System.currentTimeMillis() - t0
                        report("scan p${page + 1} ${bitmap.width}x${bitmap.height} in $millis ms: " + text.take(400))
                    }
                    assertTrue(text.isNotBlank())
                }
            }
        }
}
