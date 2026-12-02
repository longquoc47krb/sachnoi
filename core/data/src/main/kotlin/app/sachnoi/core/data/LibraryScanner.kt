package app.sachnoi.core.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** A book file found by a scan. [key] says which file it is (place, size, date): a changed file is new again. */
data class FoundBook(
    val key: String,
    val name: String,
    val sizeBytes: Long,
    /** Folder it was found in, relative to the scanned folder ("" for the folder itself). */
    val folder: String,
    val uri: Uri,
    /** Not seen by an earlier scan, so not offered (or added) before. */
    val isNew: Boolean,
)

/** Where scans look: the Download folder, or a folder the reader chose ([treeUri]). */
data class ScanSettings(
    val treeUri: String? = null,
    val folderLabel: String = DOWNLOAD_LABEL,
    /** Scan when the app opens and add new books by itself. */
    val auto: Boolean = false,
    /** What the last scan did, for the settings screen. */
    val lastSummary: String? = null,
) {
    companion object {
        const val DOWNLOAD_LABEL = "Download (thư mục mặc định)"
    }
}

/**
 * Finds book files (EPUB, PDF, MOBI, AZW) in the Download folder or a chosen folder and adds the
 * ones not seen before. Files already offered are remembered, so a book the reader deleted from the
 * library is not added back by the next automatic scan.
 *
 * Download needs "all files access" (Android 11+) or storage permission (older); a chosen folder
 * needs nothing more than the folder grant given when it was picked.
 */
@Singleton
class LibraryScanner
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val library: LibraryRepository,
    ) {
        private val prefs = context.getSharedPreferences("library_scan", Context.MODE_PRIVATE)
        private val _settings = MutableStateFlow(read())
        val settings: StateFlow<ScanSettings> = _settings.asStateFlow()

        private fun read() =
            ScanSettings(
                treeUri = prefs.getString(TREE, null),
                folderLabel = prefs.getString(LABEL, null) ?: ScanSettings.DOWNLOAD_LABEL,
                auto = prefs.getBoolean(AUTO, false),
                lastSummary = prefs.getString(SUMMARY, null),
            )

        fun setAuto(on: Boolean) {
            prefs.edit().putBoolean(AUTO, on).apply()
            _settings.value = read()
        }

        /** Scan [tree] (a folder the reader picked, already granted) instead of Download; null: back to Download. */
        fun setFolder(
            tree: Uri?,
            label: String?,
        ) {
            prefs
                .edit()
                .apply {
                    if (tree ==
                        null
                    ) {
                        remove(TREE).remove(LABEL)
                    } else {
                        putString(TREE, tree.toString()).putString(LABEL, label)
                    }
                }.apply()
            _settings.value = read()
        }

        /** Whether the scanned folder can be read now. */
        fun hasAccess(): Boolean =
            when {
                _settings.value.treeUri != null -> true
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Environment.isExternalStorageManager()
                else ->
                    context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                        PackageManager.PERMISSION_GRANTED
            }

        /** Book files under the scanned folder, newest first; [onFound] counts them while scanning. */
        suspend fun scan(onFound: (Int) -> Unit = {}): List<FoundBook> =
            withContext(Dispatchers.IO) {
                val seen = prefs.getStringSet(SEEN, emptySet()).orEmpty()
                val raw = mutableListOf<Raw>()
                val tree = _settings.value.treeUri
                if (tree != null) walkTree(Uri.parse(tree), raw, onFound) else walkFiles(downloads(), raw, onFound)
                raw
                    .sortedByDescending { it.modified }
                    .map { FoundBook(it.key, it.name, it.size, it.folder, it.uri, isNew = it.key !in seen) }
            }

        /** Adds [books] to the library and remembers them (also the ones that failed: no endless retries). */
        suspend fun add(books: List<FoundBook>): List<ImportResult> {
            if (books.isEmpty()) return emptyList()
            val results = library.importBooks(books.map { it.uri })
            remember(books)
            return results
        }

        /** The automatic scan at app start: adds new books when the setting is on. Returns how many were added. */
        suspend fun autoScan(): Int {
            if (!_settings.value.auto || !hasAccess()) return 0
            val fresh = runCatching { scan().filter { it.isNew } }.getOrDefault(emptyList())
            if (fresh.isEmpty()) return 0
            val added = add(fresh).count { it is ImportResult.Added }
            note(if (added > 0) "Tự thêm $added sách mới" else "Không có sách mới")
            return added
        }

        fun note(summary: String) {
            prefs.edit().putString(SUMMARY, summary).apply()
            _settings.value = read()
        }

        private fun remember(books: List<FoundBook>) {
            val all = prefs.getStringSet(SEEN, emptySet()).orEmpty() + books.map { it.key }
            prefs.edit().putStringSet(SEEN, all).apply()
        }

        private class Raw(
            val key: String,
            val name: String,
            val size: Long,
            val modified: Long,
            val folder: String,
            val uri: Uri,
        )

        @Suppress("DEPRECATION")
        private fun downloads(): File = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

        private suspend fun walkFiles(
            root: File,
            out: MutableList<Raw>,
            onFound: (Int) -> Unit,
        ) {
            val stack = ArrayDeque<Pair<File, Int>>()
            stack += root to 0
            var visited = 0
            while (stack.isNotEmpty() && visited < MAX_ENTRIES) {
                coroutineContext.ensureActive()
                val (dir, depth) = stack.removeLast()
                for (f in dir.listFiles().orEmpty()) {
                    visited++
                    if (f.isDirectory) {
                        if (depth < MAX_DEPTH && !f.name.startsWith(".")) stack += f to depth + 1
                    } else if (isBook(f.name)) {
                        val rel = dir.relativeTo(root).path
                        val key = "${f.absolutePath}|${f.length()}|${f.lastModified()}"
                        out += Raw(key, f.name, f.length(), f.lastModified(), rel, Uri.fromFile(f))
                        onFound(out.size)
                    }
                }
            }
        }

        private suspend fun walkTree(
            tree: Uri,
            out: MutableList<Raw>,
            onFound: (Int) -> Unit,
        ) {
            val resolver = context.contentResolver
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            val stack = ArrayDeque<Triple<String, String, Int>>()
            stack += Triple(rootId, "", 0)
            var visited = 0
            val columns =
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                )
            while (stack.isNotEmpty() && visited < MAX_ENTRIES) {
                coroutineContext.ensureActive()
                val (id, path, depth) = stack.removeLast()
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
                runCatching {
                    resolver.query(children, columns, null, null, null)?.use { c ->
                        while (c.moveToNext()) {
                            visited++
                            val childId = c.getString(0)
                            val name = c.getString(1).orEmpty()
                            val mime = c.getString(2).orEmpty()
                            val size = c.getLong(3)
                            val modified = c.getLong(4)
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                if (depth < MAX_DEPTH && !name.startsWith(".")) {
                                    stack += Triple(childId, if (path.isEmpty()) name else "$path/$name", depth + 1)
                                }
                            } else if (isBook(name)) {
                                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, childId)
                                out += Raw("$uri|$size|$modified", name, size, modified, path, uri)
                                onFound(out.size)
                            }
                        }
                    }
                }
            }
        }

        private fun isBook(name: String) = name.substringAfterLast('.', "").lowercase() in EXTENSIONS

        private companion object {
            const val TREE = "tree"
            const val LABEL = "label"
            const val AUTO = "auto"
            const val SUMMARY = "summary"
            const val SEEN = "seen"
            const val MAX_DEPTH = 8
            const val MAX_ENTRIES = 50_000
            val EXTENSIONS = setOf("epub", "pdf", "mobi", "azw", "azw3")
        }
    }
