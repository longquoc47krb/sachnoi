package app.sachnoi.parser.txt

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.text.Normalizer

/** Encodings found in Vietnamese plain-text books. */
enum class TextEncoding { UTF8, UTF8_BOM, UTF16LE, UTF16BE, WINDOWS_1258 }

/**
 * Detects the encoding and decodes to NFC text.
 *
 * Order: BOM (UTF-8/UTF-16) → strict UTF-8 → Windows-1258. Windows-1258 is decoded with a
 * built-in table because Android does not guarantee that charset. Legacy font encodings
 * (TCVN3/ABC, VNI) are not detected: they decode as Windows-1258 mojibake.
 */
object TextDecoding {
    fun detect(bytes: ByteArray): TextEncoding =
        when {
            bytes.startsWith(0xEF, 0xBB, 0xBF) -> TextEncoding.UTF8_BOM
            bytes.startsWith(0xFF, 0xFE) -> TextEncoding.UTF16LE
            bytes.startsWith(0xFE, 0xFF) -> TextEncoding.UTF16BE
            isValidUtf8(bytes) -> TextEncoding.UTF8
            else -> TextEncoding.WINDOWS_1258
        }

    fun decode(bytes: ByteArray): Pair<String, TextEncoding> {
        val encoding = detect(bytes)
        val raw =
            when (encoding) {
                TextEncoding.UTF8 -> String(bytes, Charsets.UTF_8)
                TextEncoding.UTF8_BOM -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
                TextEncoding.UTF16LE -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
                TextEncoding.UTF16BE -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
                TextEncoding.WINDOWS_1258 -> decodeWindows1258(bytes)
            }
        return Normalizer.normalize(raw, Normalizer.Form.NFC) to encoding
    }

    fun decodeWindows1258(bytes: ByteArray): String {
        val chars = CharArray(bytes.size)
        for (i in bytes.indices) {
            val b = bytes[i].toInt() and 0xFF
            chars[i] = if (b < 0x80) b.toChar() else CP1258_HIGH[b - 0x80]
        }
        return String(chars)
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean =
        try {
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
            true
        } catch (_: CharacterCodingException) {
            false
        }

    private fun ByteArray.startsWith(vararg prefix: Int) =
        size >= prefix.size && prefix.indices.all { (this[it].toInt() and 0xFF) == prefix[it] }

    /** Windows-1258 bytes 0x80–0xFF (tone marks at 0xCC, 0xD2, 0xDE, 0xEC, 0xF2 are combining). */
    private const val CP1258_HIGH: String =
        "€�‚ƒ„…†‡" +
            "ˆ‰�‹Œ���" +
            "�‘’“”•–—" +
            "˜™�›œ��Ÿ" +
            " ¡¢£¤¥¦§" +
            "¨©ª«¬­®¯" +
            "°±²³´µ¶·" +
            "¸¹º»¼½¾¿" +
            "ÀÁÂĂÄÅÆÇ" +
            "ÈÉÊË̀ÍÎÏ" +
            "ĐÑ̉ÓÔƠÖ×" +
            "ØÙÚÛÜỮß" +
            "àáâăäåæç" +
            "èéêë́íîï" +
            "đṇ̃óôơö÷" +
            "øùúûüư₫ÿ"
}
