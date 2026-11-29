package app.sachnoi.parser.mobi

import java.io.ByteArrayOutputStream

/** PalmDOC compression (type 2): a small LZ77 variant, one 4 KB text record at a time. */
internal object PalmDoc {
    fun decompress(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size * 2)
        var buf = ByteArray(0)
        var size = 0

        fun put(b: Int) {
            if (size == buf.size) buf = buf.copyOf(maxOf(16, buf.size * 2))
            buf[size++] = b.toByte()
        }
        var i = 0
        while (i < data.size) {
            val c = data.u8(i++)
            when {
                // 1..8: copy the next c bytes literally.
                c in 1..8 -> {
                    repeat(c) { if (i < data.size) put(data.u8(i++)) }
                }
                // 0, 9..0x7F: the byte itself.
                c < 0x80 -> put(c)
                // 0xC0..0xFF: a space followed by (c xor 0x80).
                c >= 0xC0 -> {
                    put(' '.code)
                    put(c xor 0x80)
                }
                // 0x80..0xBF: back-reference, 11-bit distance, 3-bit length (+3).
                else -> {
                    if (i >= data.size) break
                    val pair = ((c shl 8) or data.u8(i++)) and 0x3FFF
                    val distance = pair shr 3
                    val length = (pair and 7) + 3
                    if (distance == 0 || distance > size) throw MobiFormatException("bad PalmDOC back-reference")
                    repeat(length) { put(buf[size - distance].toInt() and 0xFF) }
                }
            }
        }
        out.write(buf, 0, size)
        return out.toByteArray()
    }
}

/**
 * HUFF/CDIC compression (type 17480, older Mobipocket books): a Huffman code over a phrase
 * dictionary whose phrases may themselves be compressed. Port of the algorithm in calibre's
 * `huffcdic.py` / KindleUnpack.
 */
internal class HuffCdic(
    huff: ByteArray,
    cdics: List<ByteArray>,
) {
    private class Code(
        val length: Int,
        val terminal: Boolean,
        val max: Long,
    )

    private val dict1: Array<Code>
    private val minCode = LongArray(33)
    private val maxCode = LongArray(33)
    private val phrases = ArrayList<ByteArray?>()
    private val phraseDone = ArrayList<Boolean>()

    init {
        if (huff.ascii(0, 4) != "HUFF") throw MobiFormatException("bad HUFF record")
        val off1 = huff.u32(8).toInt()
        val off2 = huff.u32(12).toInt()
        dict1 =
            Array(256) { i ->
                val v = huff.u32(off1 + i * 4)
                val length = (v and 0x1F).toInt()
                if (length == 0) throw MobiFormatException("bad HUFF code length")
                Code(length, v and 0x80L != 0L, ((v ushr 8) + 1 shl (32 - length)) - 1)
            }
        for (len in 1..32) {
            minCode[len] = huff.u32(off2 + (len - 1) * 8) shl (32 - len)
            maxCode[len] = ((huff.u32(off2 + (len - 1) * 8 + 4) + 1) shl (32 - len)) - 1
        }
        for (cdic in cdics) {
            if (cdic.ascii(0, 4) != "CDIC") throw MobiFormatException("bad CDIC record")
            val total = cdic.u32(8).toInt()
            val bits = cdic.u32(12).toInt()
            val n = minOf(1 shl bits, total - phrases.size)
            for (j in 0 until n) {
                val off = cdic.u16(16 + j * 2)
                val blen = cdic.u16(16 + off)
                val start = 18 + off
                phrases += cdic.copyOfRange(start, start + (blen and 0x7FFF))
                phraseDone += blen and 0x8000 != 0
            }
        }
    }

    fun decompress(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size * 3)
        unpack(data, out, depth = 0)
        return out.toByteArray()
    }

    private fun unpack(
        data: ByteArray,
        out: ByteArrayOutputStream,
        depth: Int,
    ) {
        if (depth > MAX_DEPTH) throw MobiFormatException("HUFF/CDIC recursion too deep")
        val padded = data.copyOf(data.size + 8)
        var bitsLeft = data.size.toLong() * 8
        var pos = 0
        var x = readU64(padded, pos)
        var n = 32
        while (true) {
            if (n <= 0) {
                pos += 4
                x = readU64(padded, pos)
                n += 32
            }
            val code = (x ushr n) and 0xFFFFFFFFL
            val entry = dict1[(code ushr 24).toInt()]
            var length = entry.length
            var max = entry.max
            if (!entry.terminal) {
                while (length < 32 && code < minCode[length]) length++
                max = maxCode[length]
            }
            n -= length
            bitsLeft -= length
            if (bitsLeft < 0) break
            val r = ((max - code) ushr (32 - length)).toInt()
            if (r !in phrases.indices) throw MobiFormatException("bad HUFF phrase index")
            if (!phraseDone[r]) {
                val raw = phrases[r] ?: throw MobiFormatException("recursive HUFF phrase")
                phrases[r] = null
                val inner = ByteArrayOutputStream(raw.size * 3)
                unpack(raw, inner, depth + 1)
                phrases[r] = inner.toByteArray()
                phraseDone[r] = true
            }
            out.write(phrases[r]!!)
        }
    }

    private fun readU64(
        b: ByteArray,
        at: Int,
    ): Long {
        var v = 0L
        for (k in 0 until 8) v = (v shl 8) or (b[at + k].toLong() and 0xFF)
        return v
    }

    private companion object {
        const val MAX_DEPTH = 32
    }
}
