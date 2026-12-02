package app.sachnoi.feature.voices

import android.content.Context
import android.net.Uri
import app.sachnoi.core.data.StorageAccess
import app.sachnoi.feature.player.Engines
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** A zip in Download that holds a voice (a .onnx model and tokens.txt). */
data class VoiceZip(
    /** Which file it is (place, size, date): a replaced file is new again. */
    val key: String,
    /** File name without ".zip": the name the voice gets. */
    val name: String,
    val file: File,
    val sizeBytes: Long,
    /** A voice with this name is already installed. */
    val installed: Boolean,
    /** Not tried by an earlier scan. */
    val isNew: Boolean,
)

/** What the voice scan is doing, for the voice manager. */
data class VoiceScanState(
    val hasAccess: Boolean = false,
    val running: Boolean = false,
    /** "Đang thêm giọng 2/5: Tên" while importing. */
    val progress: String? = null,
    /** How the last scan ended. */
    val summary: String? = null,
    val found: List<VoiceZip>? = null,
)

/**
 * Finds voice zips in the Download folder (also in its sub-folders) and installs the ones not tried
 * before, one after another. Files already tried are remembered, so a voice the reader deleted is not
 * brought back by the next automatic scan; "Quét ngay" tries again every voice that is not installed.
 * Needs access to Download (the same grant as the library scan).
 */
@Singleton
class VoiceFolderScanner
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private val prefs = context.getSharedPreferences("voice_scan", Context.MODE_PRIVATE)
        private val importer = VoiceImporter(context)

        private val _state = MutableStateFlow(VoiceScanState(hasAccess = StorageAccess.hasDownloadsAccess(context)))
        val state: StateFlow<VoiceScanState> = _state.asStateFlow()

        private val _auto = MutableStateFlow(prefs.getBoolean(AUTO, true))

        /** Scan when the app opens (on by default; does nothing until the reader allows file access). */
        val auto: StateFlow<Boolean> = _auto.asStateFlow()

        private val _changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        /** Emits after voices were installed, so the voice list reloads. */
        val changed: SharedFlow<Unit> = _changed.asSharedFlow()

        fun setAuto(on: Boolean) {
            prefs.edit().putBoolean(AUTO, on).apply()
            _auto.value = on
        }

        fun refreshAccess() = _state.update { it.copy(hasAccess = StorageAccess.hasDownloadsAccess(context)) }

        /** Voice zips under Download, newest first. */
        suspend fun scan(): List<VoiceZip> =
            withContext(Dispatchers.IO) {
                val tried = prefs.getStringSet(TRIED, emptySet()).orEmpty()
                val installedNames = installedNames()
                val out = mutableListOf<VoiceZip>()
                val stack = ArrayDeque<Pair<File, Int>>()
                stack += StorageAccess.downloads() to 0
                var visited = 0
                while (stack.isNotEmpty() && visited < MAX_ENTRIES) {
                    coroutineContext.ensureActive()
                    val (dir, depth) = stack.removeLast()
                    for (f in dir.listFiles().orEmpty()) {
                        visited++
                        if (f.isDirectory) {
                            if (depth < MAX_DEPTH && !f.name.startsWith(".")) stack += f to depth + 1
                        } else if (f.extension.equals("zip", ignoreCase = true) && holdsVoice(f)) {
                            val key = "${f.absolutePath}|${f.length()}|${f.lastModified()}"
                            val name = f.nameWithoutExtension
                            out += VoiceZip(key, name, f, f.length(), name in installedNames, key !in tried)
                        }
                    }
                }
                out.sortedByDescending { it.file.lastModified() }
            }

        /**
         * Installs the voices of [zips] that are not installed yet (all of them when [onlyNew] is false,
         * else only those never tried). Each is checked by speaking a test sentence, so this takes a
         * while; a voice that fails is reported and skipped.
         */
        suspend fun install(
            zips: List<VoiceZip>,
            onlyNew: Boolean,
        ): String {
            val todo = zips.filter { !it.installed && (!onlyNew || it.isNew) }
            if (todo.isEmpty()) return "Không có giọng mới trong Download."
            var added = 0
            val failed = mutableListOf<String>()
            todo.forEachIndexed { i, z ->
                _state.update { it.copy(running = true, progress = "Đang thêm giọng ${i + 1}/${todo.size}: ${z.name}") }
                try {
                    importer.import(Uri.fromFile(z.file), nameHint = z.file.name)
                    added++
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed += "${z.name}: ${e.message ?: e.javaClass.simpleName}"
                }
                // Tried, whatever the outcome: a broken zip is not retried on every start.
                prefs.edit().putStringSet(TRIED, prefs.getStringSet(TRIED, emptySet()).orEmpty() + z.key).apply()
                if (added > 0) _changed.tryEmit(Unit)
            }
            return buildString {
                append("Đã thêm $added giọng")
                if (failed.isNotEmpty()) append(", ${failed.size} giọng lỗi (${failed.joinToString("; ")})")
                append('.')
            }
        }

        /** The manual scan: lists the voice zips, then installs those not installed yet. */
        suspend fun scanAndInstall() {
            if (_state.value.running) return
            _state.update { it.copy(running = true, progress = "Đang quét Download…", summary = null) }
            try {
                val found = scan()
                _state.update { it.copy(found = found) }
                val summary = install(found, onlyNew = false)
                finish(summary, found)
            } catch (e: kotlinx.coroutines.CancellationException) {
                _state.update { it.copy(running = false, progress = null) }
                throw e
            } catch (e: Exception) {
                finish("Không quét được: ${e.message ?: e.javaClass.simpleName}", _state.value.found)
            }
        }

        /** The scan at app start: installs voices never tried, when the setting is on and access is granted. */
        suspend fun autoScan() {
            if (!_auto.value || !StorageAccess.hasDownloadsAccess(context) || _state.value.running) return
            _state.update { it.copy(running = true, progress = "Đang quét Download…") }
            try {
                val found = scan()
                if (found.none { !it.installed && it.isNew }) {
                    _state.update { it.copy(running = false, progress = null, found = found) }
                    return
                }
                finish(install(found, onlyNew = true), found)
            } catch (e: kotlinx.coroutines.CancellationException) {
                _state.update { it.copy(running = false, progress = null) }
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(running = false, progress = null) }
            }
        }

        private suspend fun finish(
            summary: String,
            before: List<VoiceZip>?,
        ) {
            val names = installedNames()
            _state.update {
                it.copy(
                    running = false,
                    progress = null,
                    summary = summary,
                    found = before?.map { z -> z.copy(installed = z.name in names, isNew = false) },
                )
            }
        }

        /** Names of voices already installed from a zip (the zip's name is kept with the voice). */
        private fun installedNames(): Set<String> {
            val root = Engines.voicesDir(context)
            return root
                .listFiles { f -> f.isDirectory && f.name.startsWith("user-") }
                .orEmpty()
                .mapNotNull { VoiceImporter.storedName(it) }
                .toSet()
        }

        /** Looks only at the zip's list of entries: a .onnx model and tokens.txt. */
        private fun holdsVoice(file: File): Boolean =
            runCatching {
                ZipFile(file).use { zip ->
                    val names =
                        zip
                            .entries()
                            .asSequence()
                            .map { it.name.substringAfterLast('/') }
                            .toList()
                    names.any { it.endsWith(".onnx", ignoreCase = true) } && "tokens.txt" in names
                }
            }.getOrDefault(false)

        private companion object {
            const val AUTO = "auto"
            const val TRIED = "tried"
            const val MAX_DEPTH = 4
            const val MAX_ENTRIES = 20_000
        }
    }
