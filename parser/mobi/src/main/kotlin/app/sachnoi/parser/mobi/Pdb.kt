package app.sachnoi.parser.mobi

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * Palm database container (what MOBI, AZW and AZW3 files are): a 78-byte header, then a table of
 * record offsets. Records are read on demand, so opening a book does not load it whole.
 */
internal class Pdb(
    file: File,
) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    private val fileLength = raf.length()

    /** Database name (often the title, truncated to 31 bytes with '_' for spaces). */
    val name: String

    /** Type + creator, e.g. "BOOKMOBI" or "TEXtREAd". */
    val typeCreator: String
    val recordCount: Int
    private val offsets: LongArray

    init {
        if (fileLength < HEADER_SIZE) throw MobiFormatException("file too short")
        val header = ByteArray(HEADER_SIZE)
        raf.seek(0)
        raf.readFully(header)
        name = String(header, 0, 32, Charsets.ISO_8859_1).substringBefore('\u0000').replace('_', ' ').trim()
        typeCreator = String(header, 60, 8, Charsets.ISO_8859_1)
        recordCount = header.u16(76)
        if (recordCount == 0 ||
            HEADER_SIZE + recordCount * 8L > fileLength
        ) {
            throw MobiFormatException("bad record table")
        }
        val table = ByteArray(recordCount * 8)
        raf.readFully(table)
        offsets = LongArray(recordCount) { table.u32(it * 8) }
        for (i in 0 until recordCount) {
            if (offsets[i] > fileLength ||
                (i > 0 && offsets[i] < offsets[i - 1])
            ) {
                throw MobiFormatException("bad record offset $i")
            }
        }
    }

    fun record(index: Int): ByteArray {
        if (index !in 0 until recordCount) throw MobiFormatException("record $index out of range")
        val start = offsets[index]
        val end = if (index + 1 < recordCount) offsets[index + 1] else fileLength
        val bytes = ByteArray((end - start).toInt())
        synchronized(raf) {
            raf.seek(start)
            raf.readFully(bytes)
        }
        return bytes
    }

    override fun close() = raf.close()

    companion object {
        const val HEADER_SIZE = 78

        /** First bytes of formats that look like Kindle books but are not PDB files. */
        fun sniff(file: File): String? {
            val head = ByteArray(8)
            val n = file.inputStream().use { it.read(head) }
            val text = String(head, 0, n.coerceAtLeast(0), Charsets.ISO_8859_1)
            return when {
                text.startsWith("êDRMION") -> "KFX có DRM"
                text.startsWith("CONT") -> "KFX"
                text.startsWith("TPZ") -> "Topaz"
                else -> null
            }
        }
    }
}

internal class MobiFormatException(
    message: String,
) : Exception(message)

internal fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xFF

internal fun ByteArray.u16(at: Int): Int = (u8(at) shl 8) or u8(at + 1)

internal fun ByteArray.u32(at: Int): Long =
    (u8(at).toLong() shl 24) or (u8(at + 1).toLong() shl 16) or (u8(at + 2).toLong() shl 8) or u8(at + 3).toLong()

internal fun ByteArray.ascii(
    at: Int,
    length: Int,
): String = if (at + length <= size) String(this, at, length, Charsets.ISO_8859_1) else ""

/** Index of [pattern] in this array at or after [from], or -1. */
internal fun ByteArray.indexOf(
    pattern: ByteArray,
    from: Int = 0,
    ignoreAsciiCase: Boolean = false,
): Int {
    outer@ for (i in from.coerceAtLeast(0)..size - pattern.size) {
        for (j in pattern.indices) {
            var a = this[i + j].toInt()
            var b = pattern[j].toInt()
            if (ignoreAsciiCase) {
                if (a in 'A'.code..'Z'.code) a += 32
                if (b in 'A'.code..'Z'.code) b += 32
            }
            if (a != b) continue@outer
        }
        return i
    }
    return -1
}
