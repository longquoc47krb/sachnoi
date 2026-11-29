package app.sachnoi.parser.mobi

import java.nio.charset.Charset

/**
 * Record 0 of a MOBI book (or of the KF8 part of a combined file): PalmDOC header, MOBI header
 * and EXTH metadata. Field offsets are from the start of the record (MobileRead wiki "MOBI").
 */
internal class MobiHeader(
    private val r0: ByteArray,
) {
    val compression = r0.u16(0)
    val textLength = r0.u32(4)
    val textRecordCount = r0.u16(8)
    val recordSize = r0.u16(10)

    /** 0 = none; 1 = old Mobipocket; 2 = Mobipocket DRM. */
    val encryption = r0.u16(12)

    val hasMobiHeader = r0.ascii(16, 4) == "MOBI"
    private val headerLength = if (hasMobiHeader) r0.u32(20).toInt() else 0

    val charset: Charset =
        when (field(0x1C)) {
            1252L -> Charset.forName("windows-1252")
            else -> Charsets.UTF_8
        }
    val version = field(0x24)?.toInt() ?: 0
    val firstImageIndex = index(0x6C)
    val huffRecord = index(0x70)
    val huffCount = field(0x74)?.toInt() ?: 0
    private val exthFlags = field(0x80) ?: 0

    /** Which optional trailing entries each text record carries (bit 0: multibyte overlap). */
    val extraFlags: Int = if (hasMobiHeader && headerLength >= 0xE4 && r0.size >= 0xF4) r0.u16(0xF2) else 0

    val ncxIndex = index(0xF4)

    /** KF8 only. */
    val fragmentIndex = if (version >= 8) index(0xF8) else null
    val skeletonIndex = if (version >= 8) index(0xFC) else null

    val fullName: String? =
        field(0x54)?.toInt()?.let { off ->
            val len = field(0x58)?.toInt() ?: 0
            if (len > 0 && off + len <= r0.size) String(r0, off, len, charset).trim() else null
        }

    /** EXTH records by type (100 author, 201 cover offset, 503 title, 524 language, 121 KF8 boundary…). */
    val exth: Map<Int, List<ByteArray>> = readExth()

    fun exthString(type: Int): String? =
        exth[type]
            ?.firstOrNull()
            ?.let { String(it, charset).trim() }
            ?.takeIf { it.isNotEmpty() }

    fun exthStrings(type: Int): List<String> =
        exth[type]
            .orEmpty()
            .map {
                String(it, charset).trim()
            }.filter { it.isNotEmpty() }

    fun exthInt(type: Int): Long? = exth[type]?.firstOrNull()?.takeIf { it.size == 4 }?.u32(0)

    /** A 32-bit field inside the MOBI header, or null when the header is too short to have it. */
    private fun field(offset: Int): Long? =
        if (hasMobiHeader && offset + 4 <= 16 + headerLength && offset + 4 <= r0.size) r0.u32(offset) else null

    /** A record index field; 0xFFFFFFFF means "none". */
    private fun index(offset: Int): Int? = field(offset)?.takeIf { it != NONE }?.toInt()

    private fun readExth(): Map<Int, List<ByteArray>> {
        if (exthFlags and 0x40L == 0L) return emptyMap()
        val start = 16 + headerLength
        if (r0.ascii(start, 4) != "EXTH") return emptyMap()
        val count = r0.u32(start + 8).toInt()
        val result = LinkedHashMap<Int, MutableList<ByteArray>>()
        var p = start + 12
        repeat(count) {
            if (p + 8 > r0.size) return result
            val type = r0.u32(p).toInt()
            val len = r0.u32(p + 4).toInt()
            if (len < 8 || p + len > r0.size) return result
            result.getOrPut(type) { ArrayList() } += r0.copyOfRange(p + 8, p + len)
            p += len
        }
        return result
    }

    companion object {
        const val NONE = 0xFFFFFFFFL
        const val COMPRESSION_NONE = 1
        const val COMPRESSION_PALMDOC = 2
        const val COMPRESSION_HUFF = 17480
        const val EXTH_AUTHOR = 100
        const val EXTH_KF8_BOUNDARY = 121
        const val EXTH_COVER_OFFSET = 201
        const val EXTH_TITLE = 503
        const val EXTH_LANGUAGE = 524
    }
}

/**
 * The book's text records, decompressed on demand. [base] is the record index of the header
 * record (0, or the KF8 boundary in combined MOBI 6 + KF8 files).
 */
internal class TextRecords(
    private val pdb: Pdb,
    private val header: MobiHeader,
    private val base: Int,
) {
    private val huff: HuffCdic? =
        if (header.compression == MobiHeader.COMPRESSION_HUFF) {
            val first = base + (header.huffRecord ?: throw MobiFormatException("HUFF book without HUFF record"))
            HuffCdic(pdb.record(first), (1 until header.huffCount).map { pdb.record(first + it) })
        } else {
            null
        }

    val count: Int = minOf(header.textRecordCount, pdb.recordCount - base - 1)

    /** All text, as stored (HTML in the book's charset). */
    fun all(): ByteArray {
        val out = java.io.ByteArrayOutputStream(header.textLength.toInt().coerceIn(0, MAX_TEXT))
        for (i in 0 until count) {
            out.write(record(i))
            if (out.size() > MAX_TEXT) throw MobiFormatException("text too large")
        }
        return out.toByteArray()
    }

    fun record(i: Int): ByteArray {
        val raw = pdb.record(base + 1 + i)
        val data = raw.copyOf(raw.size - trailingSize(raw, header.extraFlags))
        return when (header.compression) {
            MobiHeader.COMPRESSION_NONE -> data
            MobiHeader.COMPRESSION_PALMDOC -> PalmDoc.decompress(data)
            MobiHeader.COMPRESSION_HUFF -> huff!!.decompress(data)
            else -> throw MobiFormatException("unknown compression ${header.compression}")
        }
    }

    companion object {
        private const val MAX_TEXT = 256 * 1024 * 1024

        /**
         * Size of the extra entries appended to a text record: one backward-encoded size per
         * flag bit 1..15, then (bit 0) the bytes of a multibyte character split across records.
         */
        fun trailingSize(
            data: ByteArray,
            flags: Int,
        ): Int {
            var num = 0
            var f = flags ushr 1
            while (f != 0) {
                if (f and 1 != 0) num += backwardSize(data, data.size - num)
                f = f ushr 1
            }
            if (flags and 1 != 0 && data.size - num - 1 >= 0) num += (data.u8(data.size - num - 1) and 0x3) + 1
            return num.coerceAtMost(data.size)
        }

        private fun backwardSize(
            data: ByteArray,
            end: Int,
        ): Int {
            var size = end
            var bitPos = 0
            var result = 0
            while (size > 0) {
                val v = data.u8(size - 1)
                result = result or ((v and 0x7F) shl bitPos)
                bitPos += 7
                size--
                if (v and 0x80 != 0 || bitPos >= 28) break
            }
            return result
        }
    }
}

/** One entry of an INDX table: its key text and tag values. */
internal class IndexEntry(
    val key: ByteArray,
    val tags: Map<Int, List<Long>>,
) {
    fun tag(
        id: Int,
        i: Int = 0,
    ): Long? = tags[id]?.getOrNull(i)
}

/** INDX tables (KF8 skeleton/fragment tables, NCX): port of KindleUnpack's `getIndexData`. */
internal object IndexReader {
    class Table(
        val entries: List<IndexEntry>,
        /** CNCX strings by offset (titles referenced from tag values). */
        val strings: Map<Int, ByteArray>,
    )

    fun read(
        pdb: Pdb,
        index: Int,
    ): Table {
        val main = pdb.record(index)
        if (main.ascii(0, 4) != "INDX") throw MobiFormatException("not an INDX record")
        val headerLength = main.u32(4).toInt()
        val indexCount = main.u32(24).toInt()
        val cncxCount = main.u32(52).toInt()

        val strings = HashMap<Int, ByteArray>()
        for (j in 0 until cncxCount) {
            val data = pdb.record(index + indexCount + 1 + j)
            var off = 0
            while (off < data.size && data[off].toInt() != 0) {
                val start = off
                val (consumed, length) = varint(data, off)
                off += consumed
                if (off + length > data.size) break
                strings[start + j * 0x10000] = data.copyOfRange(off, off + length)
                off += length
            }
        }

        val (controlBytes, tagTable) = tagx(main, headerLength)
        val entries = ArrayList<IndexEntry>()
        for (r in index + 1..index + indexCount) {
            val data = pdb.record(r)
            if (data.ascii(0, 4) != "INDX") continue
            val idxt = data.u32(20).toInt()
            val count = data.u32(24).toInt()
            val positions = IntArray(count + 1) { j -> if (j < count) data.u16(idxt + 4 + 2 * j) else idxt }
            for (j in 0 until count) {
                val start = positions[j]
                val keyLength = data.u8(start)
                val key = data.copyOfRange(start + 1, start + 1 + keyLength)
                entries += IndexEntry(key, tagMap(controlBytes, tagTable, data, start + 1 + keyLength))
            }
        }
        return Table(entries, strings)
    }

    private class TagDef(
        val tag: Int,
        val valuesPerEntry: Int,
        val mask: Int,
        val endFlag: Int,
    )

    private fun tagx(
        data: ByteArray,
        start: Int,
    ): Pair<Int, List<TagDef>> {
        if (data.ascii(start, 4) != "TAGX") return 0 to emptyList()
        val firstEntry = data.u32(start + 4).toInt()
        val controlBytes = data.u32(start + 8).toInt()
        val tags =
            (12 until firstEntry step 4).map { i ->
                val p = start + i
                TagDef(data.u8(p), data.u8(p + 1), data.u8(p + 2), data.u8(p + 3))
            }
        return controlBytes to tags
    }

    private fun tagMap(
        controlBytes: Int,
        table: List<TagDef>,
        data: ByteArray,
        start: Int,
    ): Map<Int, List<Long>> {
        class Pending(
            val tag: Int,
            val valueCount: Int?,
            val valueBytes: Int?,
            val valuesPerEntry: Int,
        )
        val pending = ArrayList<Pending>()
        var controlIndex = 0
        var dataStart = start + controlBytes
        for (def in table) {
            if (def.endFlag == 1) {
                controlIndex++
                continue
            }
            var mask = def.mask
            var value = data.u8(start + controlIndex) and mask
            if (value == 0) continue
            if (value == mask) {
                if (Integer.bitCount(mask) > 1) {
                    val (consumed, length) = varint(data, dataStart)
                    dataStart += consumed
                    pending += Pending(def.tag, null, length, def.valuesPerEntry)
                } else {
                    pending += Pending(def.tag, 1, null, def.valuesPerEntry)
                }
            } else {
                while (mask and 1 == 0) {
                    mask = mask ushr 1
                    value = value ushr 1
                }
                pending += Pending(def.tag, value, null, def.valuesPerEntry)
            }
        }
        val result = HashMap<Int, List<Long>>()
        for (p in pending) {
            val values = ArrayList<Long>()
            if (p.valueCount != null) {
                repeat(p.valueCount * p.valuesPerEntry) {
                    val (consumed, v) = varint(data, dataStart)
                    dataStart += consumed
                    values += v.toLong()
                }
            } else {
                var total = 0
                while (total < (p.valueBytes ?: 0)) {
                    val (consumed, v) = varint(data, dataStart)
                    dataStart += consumed
                    total += consumed
                    values += v.toLong()
                }
            }
            result[p.tag] = values
        }
        return result
    }

    /** Forward variable-width integer (high bit marks the last byte). Returns (bytes consumed, value). */
    private fun varint(
        data: ByteArray,
        offset: Int,
    ): Pair<Int, Int> {
        var value = 0
        var consumed = 0
        while (offset + consumed < data.size) {
            val v = data.u8(offset + consumed)
            consumed++
            value = (value shl 7) or (v and 0x7F)
            if (v and 0x80 != 0) break
        }
        return consumed to value
    }
}
