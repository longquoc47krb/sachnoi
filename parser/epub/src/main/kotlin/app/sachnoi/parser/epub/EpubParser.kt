package app.sachnoi.parser.epub

import app.sachnoi.core.model.BookFormat
import app.sachnoi.core.model.BookMetadata
import app.sachnoi.core.model.TocEntry
import app.sachnoi.parser.api.BookParser
import app.sachnoi.parser.api.ParsedBook
import app.sachnoi.parser.api.UnsupportedBookException
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** EPUB 2 (NCX) and EPUB 3 (nav) parser: zip + OPF + XHTML via Jsoup. */
class EpubParser : BookParser {
    override val supportedFormats = setOf(BookFormat.EPUB)

    override suspend fun open(file: File): ParsedBook {
        val zip =
            try {
                ZipFile(file)
            } catch (e: ZipException) {
                throw UnsupportedBookException("Not a zip/EPUB file: ${file.name}", e)
            }
        return try {
            EpubBook.read(zip, fallbackTitle = file.nameWithoutExtension)
        } catch (e: UnsupportedBookException) {
            zip.close()
            throw e
        } catch (e: Exception) {
            zip.close()
            throw UnsupportedBookException("Invalid EPUB: ${file.name}", e)
        }
    }
}

internal class EpubBook private constructor(
    private val zip: ZipFile,
    override val metadata: BookMetadata,
    /** Zip entry path of each chapter (linear spine items). */
    private val chapterPaths: List<String>,
    override val toc: List<TocEntry>,
    /** Zip entry path of the cover image, if declared. */
    private val coverPath: String?,
) : ParsedBook {
    override val chapterCount: Int get() = chapterPaths.size

    override suspend fun chapterText(chapterIndex: Int): String {
        val path = chapterPaths[chapterIndex]
        val doc = Jsoup.parse(zip.readText(path), "")
        return HtmlText.extract(doc)
    }

    override suspend fun coverImage(): ByteArray? =
        coverPath?.let { path -> zip.getEntry(path)?.let { entry -> zip.getInputStream(entry).use { it.readBytes() } } }

    override fun close() = zip.close()

    companion object {
        private const val OPF_MEDIA_TYPE_XHTML = "application/xhtml+xml"

        fun read(
            zip: ZipFile,
            fallbackTitle: String,
        ): EpubBook {
            if (zip.getEntry("META-INF/encryption.xml")?.let { hasDrm(zip) } == true) {
                throw UnsupportedBookException("EPUB is DRM-protected")
            }
            val container = xml(zip.readText("META-INF/container.xml"))
            val opfPath =
                container.selectFirst("rootfile[full-path]")?.attr("full-path")
                    ?: throw UnsupportedBookException("container.xml has no rootfile")
            val opf = xml(zip.readText(opfPath))

            val manifest =
                opf.select("manifest > item").associateBy(
                    keySelector = { it.attr("id") },
                    valueTransform = {
                        ManifestItem(
                            resolve(opfPath, it.attr("href")),
                            it.attr("media-type"),
                            it.attr("properties"),
                        )
                    },
                )
            val chapterPaths =
                opf
                    .select("spine > itemref")
                    .filter { it.attr("linear") != "no" }
                    .mapNotNull { manifest[it.attr("idref")] }
                    .filter {
                        it.mediaType == OPF_MEDIA_TYPE_XHTML ||
                            it.path.endsWith(".html") ||
                            it.path.endsWith(".xhtml")
                    }.map { it.path }
                    .filter { zip.getEntry(it) != null }
            if (chapterPaths.isEmpty()) throw UnsupportedBookException("EPUB has no readable chapters")

            val metadata =
                BookMetadata(
                    title =
                        opf
                            .selectFirst("metadata > dc|title")
                            ?.text()
                            ?.trim()
                            .orEmpty()
                            .ifEmpty { fallbackTitle },
                    authors =
                        opf
                            .select(
                                "metadata > dc|creator",
                            ).map { it.text().trim() }
                            .filter { it.isNotEmpty() },
                    language = opf.selectFirst("metadata > dc|language")?.text()?.trim(),
                )

            val navItem = manifest.values.firstOrNull { "nav" in it.properties.split(' ') }
            val ncxItem =
                opf.selectFirst("spine")?.attr("toc")?.let { manifest[it] }
                    ?: manifest.values.firstOrNull { it.mediaType == "application/x-dtbncx+xml" }
            val rawToc =
                when {
                    navItem != null && zip.getEntry(navItem.path) != null -> navToc(zip, navItem.path)
                    ncxItem != null && zip.getEntry(ncxItem.path) != null -> ncxToc(zip, ncxItem.path)
                    else -> emptyList()
                }
            val chapterIndexByPath = chapterPaths.withIndex().associate { (i, p) -> p to i }
            val toc =
                rawToc.mapNotNull { (title, path, depth) ->
                    chapterIndexByPath[path]?.let { TocEntry(title, it, depth) }
                }
            // EPUB 3: properties="cover-image"; EPUB 2: <meta name="cover" content="<item id>">.
            val coverId = opf.selectFirst("metadata > meta[name=cover]")?.attr("content")
            val cover =
                manifest.values.firstOrNull { "cover-image" in it.properties.split(' ') }
                    ?: coverId?.let { manifest[it] }?.takeIf { it.mediaType.startsWith("image/") }
            return EpubBook(zip, metadata, chapterPaths, toc, cover?.path?.takeIf { zip.getEntry(it) != null })
        }

        private data class ManifestItem(
            val path: String,
            val mediaType: String,
            val properties: String,
        )

        private data class RawTocEntry(
            val title: String,
            val path: String,
            val depth: Int,
        )

        private fun navToc(
            zip: ZipFile,
            navPath: String,
        ): List<RawTocEntry> {
            val doc = Jsoup.parse(zip.readText(navPath), "")
            val nav =
                doc.select("nav").firstOrNull { it.attr("epub:type") == "toc" || it.attr("role") == "doc-toc" }
                    ?: doc.selectFirst("nav")
                    ?: return emptyList()
            return nav.select("a[href]").map { a ->
                RawTocEntry(
                    title = a.text().trim(),
                    path = resolve(navPath, a.attr("href")),
                    depth = a.parents().count { it.tagName() == "ol" } - 1,
                )
            }
        }

        private fun ncxToc(
            zip: ZipFile,
            ncxPath: String,
        ): List<RawTocEntry> {
            val doc = xml(zip.readText(ncxPath))
            return doc.select("navPoint").mapNotNull { point ->
                val src = point.selectFirst("> content")?.attr("src") ?: return@mapNotNull null
                RawTocEntry(
                    title =
                        point
                            .selectFirst("> navLabel > text")
                            ?.text()
                            ?.trim()
                            .orEmpty(),
                    path = resolve(ncxPath, src),
                    depth = point.parents().count { it.tagName() == "navPoint" },
                )
            }
        }

        /** Adobe font obfuscation also uses encryption.xml; only other algorithms mean real DRM. */
        private fun hasDrm(zip: ZipFile): Boolean {
            val fontObfuscation =
                setOf("http://www.idpf.org/2008/embedding", "http://ns.adobe.com/pdf/enc#RC")
            return xml(zip.readText("META-INF/encryption.xml"))
                .select("EncryptionMethod")
                .any { it.attr("Algorithm") !in fontObfuscation }
        }

        private fun xml(text: String): Document = Jsoup.parse(text, "", Parser.xmlParser())

        /** Resolves [href] (URL-encoded, maybe with #fragment) against the zip path of [base]. */
        internal fun resolve(
            base: String,
            href: String,
        ): String {
            val noFragment = href.substringBefore('#')
            val path =
                runCatching {
                    URLDecoder.decode(
                        noFragment.replace("+", "%2B"),
                        "UTF-8",
                    )
                }.getOrDefault(noFragment)
            val dir = base.substringBeforeLast('/', missingDelimiterValue = "")
            val segments = ArrayDeque<String>()
            (if (dir.isEmpty()) path else "$dir/$path").split('/').forEach { seg ->
                when (seg) {
                    "", "." -> Unit
                    ".." -> segments.removeLastOrNull()
                    else -> segments.addLast(seg)
                }
            }
            return segments.joinToString("/")
        }
    }
}

private fun ZipFile.readText(path: String): String {
    val entry = getEntry(path) ?: throw UnsupportedBookException("Missing entry: $path")
    return getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
}

/** Converts XHTML into plain text: one paragraph per line. */
internal object HtmlText {
    private val BLOCK_TAGS =
        setOf(
            "p",
            "div",
            "section",
            "article",
            "aside",
            "header",
            "footer",
            "blockquote",
            "pre",
            "li",
            "dt",
            "dd",
            "h1",
            "h2",
            "h3",
            "h4",
            "h5",
            "h6",
            "tr",
            "table",
            "figcaption",
            "hr",
            "body",
        )
    private val SKIP_TAGS = setOf("script", "style", "head", "rt", "rp", "svg", "math")
    private val SPACES = Regex("[ \\t\\u00A0\\u200B\\r]+")

    fun extract(doc: Document): String {
        val sb = StringBuilder()
        appendNode(doc.body(), sb)
        return sb
            .lineSequence()
            .map { it.replace(SPACES, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun appendNode(
        element: Element,
        sb: StringBuilder,
    ) {
        for (node in element.childNodes()) {
            when (node) {
                is org.jsoup.nodes.TextNode -> sb.append(node.wholeText.replace('\n', ' '))
                is Element -> {
                    val tag = node.normalName()
                    when {
                        tag in SKIP_TAGS -> Unit
                        tag == "br" -> sb.append('\n')
                        tag == "img" -> Unit
                        tag in BLOCK_TAGS -> {
                            sb.append('\n')
                            appendNode(node, sb)
                            sb.append('\n')
                        }
                        else -> appendNode(node, sb)
                    }
                }
            }
        }
    }
}
