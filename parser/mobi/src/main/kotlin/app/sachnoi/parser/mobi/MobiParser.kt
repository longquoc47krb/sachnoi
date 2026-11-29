package app.sachnoi.parser.mobi

import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.BookMetadata
import app.sachnoi.core.model.TocEntry
import app.sachnoi.parser.api.BookParser
import app.sachnoi.parser.api.ParsedBook
import app.sachnoi.parser.api.UnsupportedBookException
import app.sachnoi.parser.epub.HtmlText
import org.jsoup.Jsoup
import java.io.File
import java.nio.charset.Charset

/**
 * MOBI 6, AZW and AZW3 (KF8) reader in pure Kotlin.
 *
 * - MOBI 6: one HTML stream; chapters are cut at `<mbp:pagebreak/>` and at table-of-contents
 *   targets (NCX index, or the `filepos` links of the book's own TOC page).
 * - KF8: the HTML files are rebuilt from the skeleton and fragment index tables; each file is a
 *   chapter, like an EPUB spine item. Combined MOBI 6 + KF8 files use the KF8 part.
 *
 * DRM-protected files are refused, never decrypted.
 */
class MobiParser : BookParser {
    override val supportedFormats = setOf(BookFormat.MOBI)

    override suspend fun open(file: File): ParsedBook {
        Pdb.sniff(file)?.let { kind ->
            throw UnsupportedBookException(
                "Định dạng $kind (Kindle mới) chưa được hỗ trợ. Hãy dùng file MOBI, AZW3 hoặc EPUB.",
            )
        }
        val pdb =
            try {
                Pdb(file)
            } catch (e: Exception) {
                throw UnsupportedBookException("File MOBI hỏng hoặc không đúng định dạng: ${file.name}", e)
            }
        return try {
            MobiBook.read(pdb, fallbackTitle = file.nameWithoutExtension)
        } catch (e: UnsupportedBookException) {
            pdb.close()
            throw e
        } catch (e: Exception) {
            pdb.close()
            throw UnsupportedBookException("Không đọc được file MOBI: ${file.name} (${e.message})", e)
        }
    }

    companion object {
        const val DRM_MESSAGE =
            "Sách này có DRM (khoá bản quyền của Amazon). Sách Nói không mở được và không gỡ DRM. " +
                "Hãy dùng bản không có DRM của sách."
    }
}

internal class MobiBook private constructor(
    private val pdb: Pdb,
    override val metadata: BookMetadata,
    override val toc: List<TocEntry>,
    private val chapters: List<Chapter>,
    private val coverRecord: Int?,
) : ParsedBook {
    /** A chapter is produced from the book's HTML on demand. */
    fun interface Chapter {
        fun html(): String
    }

    override val chapterCount: Int get() = chapters.size

    override suspend fun chapterText(chapterIndex: Int): String =
        HtmlText.extract(Jsoup.parse(chapters[chapterIndex].html(), ""))

    override suspend fun coverImage(): ByteArray? =
        coverRecord
            ?.let {
                runCatching { pdb.record(it) }.getOrNull()
            }?.takeIf { isImage(it) }

    override fun close() = pdb.close()

    companion object {
        private val PAGEBREAK = "<mbp:pagebreak".toByteArray(Charsets.ISO_8859_1)
        private val GUIDE_TOC = Regex("""<reference\b[^>]*\btype\s*=\s*["']?toc["']?[^>]*>""", RegexOption.IGNORE_CASE)
        private val FILEPOS = Regex("""\bfilepos\s*=\s*["']?0*(\d+)""", RegexOption.IGNORE_CASE)
        private val TOC_LINK =
            Regex(
                """<a\b[^>]*\bfilepos\s*=\s*["']?0*(\d+)[^>]*>(.*?)</a>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            )

        fun read(
            pdb: Pdb,
            fallbackTitle: String,
        ): MobiBook {
            val isMobi = pdb.typeCreator == "BOOKMOBI"
            val isPalmDoc = pdb.typeCreator == "TEXtREAd"
            if (!isMobi &&
                !isPalmDoc
            ) {
                throw UnsupportedBookException("Không phải sách MOBI (${pdb.typeCreator.trim()})")
            }
            val h0 = MobiHeader(pdb.record(0))
            if (h0.encryption != 0) throw UnsupportedBookException(MobiParser.DRM_MESSAGE)

            // Combined files carry a KF8 book after a boundary record: prefer it (better structure).
            var base = 0
            var header = h0
            val boundary = h0.exthInt(MobiHeader.EXTH_KF8_BOUNDARY)?.toInt()
            if (h0.version < 8 && boundary != null && boundary in 1 until pdb.recordCount) {
                val k8 = runCatching { MobiHeader(pdb.record(boundary)) }.getOrNull()
                if (k8 != null && k8.version >= 8 && k8.hasMobiHeader) {
                    if (k8.encryption != 0) throw UnsupportedBookException(MobiParser.DRM_MESSAGE)
                    base = boundary
                    header = k8
                }
            }

            val metadata =
                BookMetadata(
                    title =
                        h0.exthString(MobiHeader.EXTH_TITLE) ?: h0.fullName?.takeIf { it.isNotBlank() }
                            ?: pdb.name.ifBlank { fallbackTitle },
                    authors = h0.exthStrings(MobiHeader.EXTH_AUTHOR),
                    language = h0.exthString(MobiHeader.EXTH_LANGUAGE),
                )
            val cover =
                h0
                    .exthInt(MobiHeader.EXTH_COVER_OFFSET)
                    ?.takeIf { it != MobiHeader.NONE }
                    ?.let { offset ->
                        h0.firstImageIndex?.let { (it + offset).toInt() }
                    }?.takeIf { it in 0 until pdb.recordCount }

            val raw = TextRecords(pdb, header, base).all()
            val charset = header.charset
            val skeleton = header.skeletonIndex
            val fragments = header.fragmentIndex
            val (chapters, toc) =
                when {
                    isPalmDoc || !h0.hasMobiHeader -> plainText(raw, charset)
                    header.version >= 8 && skeleton != null && fragments != null ->
                        kf8(pdb, base, header, raw, base + skeleton, base + fragments)
                    else -> mobi6(pdb, base, header, raw)
                }
            if (chapters.isEmpty()) throw UnsupportedBookException("Sách MOBI không có nội dung đọc được")
            return MobiBook(pdb, metadata, toc, chapters, cover)
        }

        // ------------------------------------------------------------------ KF8

        private class Fragment(
            val insertPos: Long,
            val fileNumber: Int,
            val length: Int,
        )

        private fun kf8(
            pdb: Pdb,
            base: Int,
            header: MobiHeader,
            raw: ByteArray,
            skeletonRecord: Int,
            fragmentRecord: Int,
        ): Pair<List<Chapter>, List<TocEntry>> {
            val frags =
                IndexReader.read(pdb, fragmentRecord).entries.map { e ->
                    Fragment(
                        insertPos = String(e.key, Charsets.ISO_8859_1).trim().toLong(),
                        fileNumber = e.tag(3)?.toInt() ?: -1,
                        length = e.tag(6, 1)?.toInt() ?: 0,
                    )
                }
            val ranges = ArrayList<LongRange>()
            val chapters = ArrayList<Chapter>()
            var fragPtr = 0
            for (s in IndexReader.read(pdb, skeletonRecord).entries) {
                val count = s.tag(1)?.toInt() ?: 0
                val start = s.tag(6, 0)?.toInt() ?: continue
                val length = s.tag(6, 1)?.toInt() ?: continue
                val parts =
                    frags
                        .subList(
                            fragPtr.coerceAtMost(frags.size),
                            (fragPtr + count).coerceAtMost(frags.size),
                        ).toList()
                fragPtr += count
                val end = start + length + parts.sumOf { it.length }
                ranges += start.toLong() until end.toLong()
                chapters += Chapter { rebuild(raw, start, length, parts).toString(header.charset) }
            }
            val toc =
                header.ncxIndex
                    ?.let { ncx ->
                        ncxToc(pdb, base + ncx, header.charset) { pos, fid ->
                            pos?.let { p -> ranges.indexOfFirst { p in it }.takeIf { it >= 0 } }
                                ?: fid?.let { frags.getOrNull(it)?.fileNumber }
                        }
                    }.orEmpty()
            return chapters to toc
        }

        /** Inserts each fragment into its skeleton at the recorded position (KindleUnpack's algorithm). */
        private fun rebuild(
            raw: ByteArray,
            skeletonStart: Int,
            skeletonLength: Int,
            fragments: List<Fragment>,
        ): ByteArray {
            var skeleton = raw.copyOfRange(skeletonStart, (skeletonStart + skeletonLength).coerceAtMost(raw.size))
            var basePtr = skeletonStart + skeletonLength
            for (f in fragments) {
                val slice = raw.copyOfRange(basePtr.coerceAtMost(raw.size), (basePtr + f.length).coerceAtMost(raw.size))
                val at = (f.insertPos - skeletonStart).toInt().coerceIn(0, skeleton.size)
                skeleton = skeleton.copyOfRange(0, at) + slice + skeleton.copyOfRange(at, skeleton.size)
                basePtr += f.length
            }
            return skeleton
        }

        // ------------------------------------------------------------------ MOBI 6

        private fun mobi6(
            pdb: Pdb,
            base: Int,
            header: MobiHeader,
            raw: ByteArray,
        ): Pair<List<Chapter>, List<TocEntry>> {
            val charset = header.charset

            class Target(
                val title: String,
                val pos: Int,
                val depth: Int,
            )
            val fromNcx =
                header.ncxIndex?.let { ncx ->
                    runCatching {
                        ncxEntries(pdb, base + ncx, charset).mapNotNull { (title, pos, _, depth) ->
                            pos?.let { Target(title, it.toInt(), depth) }
                        }
                    }.getOrNull()
                }
            // The NCX lists entries level by level; the reader wants book order.
            val targets =
                (
                    fromNcx?.takeIf { it.isNotEmpty() }
                        ?: guideToc(raw, charset).map { (title, pos) -> Target(title, pos, 0) }
                ).sortedBy { it.pos }

            val points = sortedSetOf(0)
            var at = raw.indexOf(PAGEBREAK, 0, ignoreAsciiCase = true)
            while (at >= 0) {
                points += at
                at = raw.indexOf(PAGEBREAK, at + 1, ignoreAsciiCase = true)
            }
            for (t in targets) if (t.pos in 1 until raw.size) points += snapToTag(raw, t.pos)
            val bounds = points.toList() + raw.size
            val sections = (0 until bounds.size - 1).map { bounds[it] until bounds[it + 1] }.filter { !it.isEmpty() }

            // Drop sections without readable text (page-break runs, image-only pages).
            val kept =
                sections.filter { r ->
                    HtmlText.extract(Jsoup.parse(String(raw, r.first, r.last - r.first + 1, charset), "")).isNotBlank()
                }
            if (kept.isEmpty()) return emptyList<Chapter>() to emptyList()
            val chapters = kept.map { r -> Chapter { String(raw, r.first, r.last - r.first + 1, charset) } }
            val toc =
                targets.map { t ->
                    // The section holding the target, or the next one with text.
                    val idx = kept.indexOfFirst { t.pos <= it.last }.takeIf { it >= 0 } ?: kept.lastIndex
                    TocEntry(t.title, idx, t.depth)
                }
            return chapters to toc
        }

        /** Moves [pos] back to the start of the tag it falls inside, so a cut never splits a tag. */
        private fun snapToTag(
            raw: ByteArray,
            pos: Int,
        ): Int {
            var i = pos
            while (i > 0 && pos - i < MAX_TAG_LENGTH) {
                when (raw[i].toInt().toChar()) {
                    '<' -> return i
                    '>' -> return pos
                }
                i--
            }
            return pos
        }

        /** The `filepos` links of the book's own TOC page, found through `<guide><reference type="toc">`. */
        private fun guideToc(
            raw: ByteArray,
            charset: Charset,
        ): List<Pair<String, Int>> {
            val head = String(raw, 0, minOf(raw.size, HEAD_SCAN), charset)
            val ref = GUIDE_TOC.find(head)?.value ?: return emptyList()
            val tocPos =
                FILEPOS
                    .find(ref)
                    ?.groupValues
                    ?.get(1)
                    ?.toIntOrNull() ?: return emptyList()
            if (tocPos !in raw.indices) return emptyList()
            var end = raw.indexOf(PAGEBREAK, tocPos + 1, ignoreAsciiCase = true)
            if (end < 0) end = minOf(raw.size, tocPos + HEAD_SCAN)
            val page = String(raw, tocPos, end - tocPos, charset)
            return TOC_LINK
                .findAll(page)
                .mapNotNull { m ->
                    val pos = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                    val title = Jsoup.parse(m.groupValues[2]).text().trim()
                    if (title.isEmpty() || pos == tocPos) null else title to pos
                }.toList()
        }

        // ------------------------------------------------------------------ NCX (both formats)

        private data class NcxEntry(
            val title: String,
            val pos: Long?,
            val fid: Int?,
            val depth: Int,
        )

        private fun ncxEntries(
            pdb: Pdb,
            record: Int,
            charset: Charset,
        ): List<NcxEntry> {
            val table = IndexReader.read(pdb, record)
            return table.entries.mapNotNull { e ->
                val title =
                    e
                        .tag(3)
                        ?.toInt()
                        ?.let { table.strings[it] }
                        ?.let { String(it, charset).trim() }
                if (title.isNullOrEmpty()) return@mapNotNull null
                NcxEntry(
                    title = title,
                    pos = e.tag(1),
                    fid = e.tag(6, 0)?.toInt(),
                    depth = e.tag(4)?.toInt() ?: 0,
                )
            }
        }

        private fun ncxToc(
            pdb: Pdb,
            record: Int,
            charset: Charset,
            chapterOf: (pos: Long?, fid: Int?) -> Int?,
        ): List<TocEntry> =
            runCatching {
                // The NCX lists entries level by level; the reader wants book order.
                ncxEntries(pdb, record, charset)
                    .mapNotNull { e ->
                        chapterOf(e.pos, e.fid)?.let {
                            Triple(
                                TocEntry(e.title, it, e.depth),
                                it,
                                e.pos ?: 0L,
                            )
                        }
                    }.sortedWith(compareBy({ it.second }, { it.third }))
                    .map { it.first }
            }.getOrDefault(emptyList())

        // ------------------------------------------------------------------ PalmDOC

        private fun plainText(
            raw: ByteArray,
            charset: Charset,
        ): Pair<List<Chapter>, List<TocEntry>> {
            val text = String(raw, charset)
            if (text.isBlank()) return emptyList<Chapter>() to emptyList()
            val html =
                text.lines().joinToString("") { line ->
                    "<p>" + line.replace("&", "&amp;").replace("<", "&lt;") + "</p>"
                }
            return listOf(Chapter { html }) to emptyList()
        }

        private fun isImage(b: ByteArray): Boolean =
            b.size > 4 &&
                (
                    (b.u8(0) == 0xFF && b.u8(1) == 0xD8) ||
                        (b.u8(0) == 0x89 && b.ascii(1, 3) == "PNG") ||
                        b.ascii(0, 3) == "GIF"
                )

        private const val MAX_TAG_LENGTH = 1024
        private const val HEAD_SCAN = 64 * 1024
    }
}
