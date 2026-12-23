package app.sachnoi.text.normalizer

import app.sachnoi.text.phonemizer.VietnamesePhonemizer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.text.Normalizer

/**
 * Technical checks of the Vietnamese speech text over the corpus in testdata/tts/vietnamese
 * (built by tools/phonemizer/build_pronunciation_corpus.py from real book text).
 *
 * The path is the one the player uses for a Piper voice: VietnameseNormalizer, then
 * VietnamesePhonemizer. "expected" is espeak-ng's output, which the voices were trained on.
 *
 * These are technical checks only (right phonemes, right tone, no letter-by-letter spelling,
 * Unicode variants equal). Whether a voice then *sounds* right is judged by listening; a model
 * that says a correct phoneme string badly is not caught here.
 *
 * Writes build/reports/pronunciation/report.tsv (input, normalized, phonemes, ids, result).
 */
class PronunciationCorpusTest {
    private val dir = File("testdata/tts/vietnamese")
    private val phonemizer = VietnamesePhonemizer.instance
    private val tokenIds: Map<String, Int> =
        File("text/phonemizer-vi/src/test/resources/piper-tokens.txt")
            .readText()
            .lines()
            .filter { it.isNotEmpty() }
            .associate { it.substringBeforeLast(' ') to it.substringAfterLast(' ').toInt() }
    private val report = StringBuilder("file\tgroup\tinput\tnormalized\tphonemes\tids\tresult\n")

    private fun speech(text: String): Pair<String, String> {
        val normalized = VietnameseNormalizer.normalize(text)
        return normalized to phonemizer.phonemize(normalized)
    }

    private fun ids(phonemes: String): String =
        phonemes.codePoints().toArray().joinToString(",") { cp -> tokenIds[String(Character.toChars(cp))]?.toString() ?: "?" }

    private fun cases(name: String): List<JSONObject> = JSONArray(File(dir, name).readText()).let { a -> (0 until a.length()).map(a::getJSONObject) }

    private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)

    /** espeak-ng (vi) writes the tone as a digit or mark after the vowel: sắc ɜ, huyền 2, hỏi 4, ngã 5, nặng 6. */
    private val toneSign = mapOf("sắc" to "ɜ", "huyền" to "2", "hỏi" to "4", "ngã" to "5", "nặng" to "6")

    private fun checkSyllables(name: String): List<String> {
        val failures = mutableListOf<String>()
        for (c in cases(name)) {
            val text = c.getString("text")
            val expected = c.optString("expected").takeIf { it.isNotEmpty() && it != "null" }
            val (normalized, phonemes) = speech(text)
            val problems = mutableListOf<String>()
            if (normalized != text) problems += "normalizer changed the word"
            if (!phonemizer.isFullyKnown(text)) problems += "unknown syllable (spelled letter by letter)"
            if (expected != null && nfc(phonemes) != nfc(expected)) problems += "phonemes differ from espeak-ng ($expected)"
            val tone = c.getString("tone")
            val signs = toneSign.values.filter { it in phonemes }
            when {
                tone == "ngang" && signs.isNotEmpty() -> problems += "ngang has tone sign $signs"
                tone != "ngang" && signs != listOf(toneSign.getValue(tone)) -> problems += "tone $tone gives $signs"
            }
            if ('?' in ids(phonemes)) problems += "phoneme not in Piper tokens"
            val result = if (problems.isEmpty()) "OK" else problems.joinToString("; ")
            report.append("$name\t${c.getString("group")}\t$text\t$normalized\t$phonemes\t${ids(phonemes)}\t$result\n")
            if (problems.isNotEmpty()) failures += "$name: $text → $phonemes: $result"
        }
        return failures
    }

    @Test
    fun `corpus passes the technical checks`() {
        val failures = mutableListOf<String>()
        listOf(
            "vowels.json",
            "complex_rhymes.json",
            "consonants.json",
            "final_consonants.json",
            "tones.json",
            "difficult_words.json",
        ).forEach { failures += checkSyllables(it) }

        for (c in cases("minimal_pairs.json")) {
            val a = speech(c.getString("a")).second
            val b = speech(c.getString("b")).second
            val differ = nfc(a) != nfc(b)
            val ok = differ == c.getBoolean("mustDiffer")
            report.append("minimal_pairs.json\t${c.getString("group")}\t${c.getString("a")} / ${c.getString("b")}\t\t$a / $b\t\t${if (ok) "OK" else "FAIL"}\n")
            if (!ok) failures += "pair ${c.getString("a")}/${c.getString("b")} (${c.getString("group")}): $a / $b"
        }

        for (c in cases("unicode_cases.json")) {
            val text = c.getString("text")
            val (normalized, phonemes) = speech(text)
            val want = speech(c.getString("sameAs")).second
            val ok = nfc(phonemes) == nfc(want)
            report.append("unicode_cases.json\t${c.getString("group")}\t$text\t$normalized\t$phonemes\t${ids(phonemes)}\t${if (ok) "OK" else "FAIL want $want"}\n")
            if (!ok) failures += "unicode ${c.getString("group")}: \"$text\" → $phonemes, want $want"
        }

        for (name in listOf("sentences.json", "audiobook_passages.json")) {
            for (c in cases(name)) {
                val text = c.getString("text")
                val (normalized, phonemes) = speech(text)
                val unknown = Regex("""\p{L}+""").findAll(normalized).map { it.value }.filterNot { phonemizer.isFullyKnown(it) }.toList()
                val ok = phonemes.isNotEmpty() && '?' !in ids(phonemes)
                report.append("$name\t${c.getString("group")}\t$text\t$normalized\t$phonemes\t\t${if (ok) "OK" else "FAIL"} ${if (unknown.isEmpty()) "" else "spelled: $unknown"}\n")
                if (!ok) failures += "$name: $text"
            }
        }

        val out = File("text/normalizer-vi/build/reports/pronunciation").apply { mkdirs() }
        File(out, "report.tsv").writeText(report.toString())
        println("pronunciation corpus: ${failures.size} failures; report: ${File(out, "report.tsv").absolutePath}")
        assertTrue("${failures.size} failures:\n" + failures.take(40).joinToString("\n"), failures.isEmpty())
    }
}
