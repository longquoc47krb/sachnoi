package app.sachnoi.core.data

import android.content.Context
import android.net.Uri
import app.sachnoi.core.database.SachNoiDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Backup to one .zip the reader keeps where they like (Cá nhân › Sao lưu và khôi phục): the
 * database (books, positions, history, bookmarks, pronunciations), the settings, and the books
 * themselves with their covers and corrected/OCR text. Not included: downloaded voices (large, can
 * be downloaded again), caches, and the Gemini API key.
 *
 * Restoring replaces the current data; the app must restart afterwards to reopen the database.
 */
@Singleton
class BackupManager
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val database: SachNoiDatabase,
    ) {
        class BackupException(
            message: String,
        ) : IOException(message)

        private val root get() = context.filesDir.parentFile ?: context.filesDir

        /** Paths (relative to the app's data folder) that are backed up. */
        private val sources: List<String>
            get() =
                listOf(
                    "databases/$DB_NAME",
                    "files/books",
                    "files/covers",
                    "files/overrides",
                    "files/datastore",
                ) + PREFS.map { "shared_prefs/$it.xml" }

        /** Writes the backup to [target]; returns the number of files saved. */
        suspend fun export(target: Uri): Int =
            withContext(Dispatchers.IO) {
                // Fold the write-ahead log into the database file, so the one file is complete.
                database.openHelper.writableDatabase
                    .query("PRAGMA wal_checkpoint(FULL)")
                    .use { it.moveToFirst() }
                var count = 0
                val out =
                    context.contentResolver.openOutputStream(target)
                        ?: throw BackupException("Không ghi được file sao lưu")
                ZipOutputStream(out.buffered()).use { zip ->
                    zip.putNextEntry(ZipEntry(MARKER))
                    zip.write("Sách Nói backup v$VERSION".toByteArray())
                    zip.closeEntry()
                    for (path in sources) {
                        val file = File(root, path)
                        file.walkTopDown().filter { it.isFile }.forEach { f ->
                            zip.putNextEntry(ZipEntry(f.relativeTo(root).invariantSeparatorsPath))
                            f.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                            count++
                        }
                    }
                }
                count
            }

        /**
         * Replaces the current data with the backup at [source]. Checks the file first and stages it
         * aside, so a wrong or broken file leaves everything as it was. The caller restarts the app.
         */
        suspend fun restore(source: Uri) =
            withContext(Dispatchers.IO) {
                val staging = File(context.cacheDir, "restore").apply { deleteRecursively() }
                staging.mkdirs()
                try {
                    var marked = false
                    val input =
                        context.contentResolver.openInputStream(source) ?: throw BackupException("Không mở được file")
                    ZipInputStream(input.buffered()).use { zip ->
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            if (entry.isDirectory) continue
                            if (entry.name == MARKER) {
                                marked = true
                                continue
                            }
                            val target = File(staging, entry.name).canonicalFile
                            // Only the folders a backup writes, and never outside them ("zip slip").
                            val allowed =
                                target.path.startsWith(staging.canonicalPath + File.separator) &&
                                    sources.any { entry.name == it || entry.name.startsWith("$it/") }
                            if (!allowed) continue
                            target.parentFile?.mkdirs()
                            target.outputStream().use { zip.copyTo(it) }
                        }
                    }
                    if (!marked || !File(staging, "databases/$DB_NAME").isFile) {
                        throw BackupException("Đây không phải file sao lưu của Sách Nói")
                    }
                    database.close()
                    for (path in sources) File(root, path).deleteRecursively()
                    File(root, "databases/$DB_NAME-wal").delete()
                    File(root, "databases/$DB_NAME-shm").delete()
                    staging.walkTopDown().filter { it.isFile }.forEach { f ->
                        val dest = File(root, f.relativeTo(staging).path)
                        dest.parentFile?.mkdirs()
                        if (!f.renameTo(dest)) f.copyTo(dest, overwrite = true)
                    }
                } finally {
                    staging.deleteRecursively()
                }
            }

        private companion object {
            const val DB_NAME = "sachnoi.db"
            const val MARKER = "sachnoi-backup.txt"
            const val VERSION = 1

            /** Settings files worth keeping (not the Gemini key, not caches). */
            val PREFS = listOf("voice_labels", "listening_stats", "ui_settings")
        }
    }
