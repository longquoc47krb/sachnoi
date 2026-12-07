package app.sachnoi.core.data.voices

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads the online voice catalog into [VoiceCatalog] and keeps the last good copy on the phone.
 * [loadSaved] is also what the download worker calls: it runs in a fresh process, with nothing read yet.
 */
@Singleton
class VoiceCatalogSync
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        init {
            loadSaved(context)
        }

        /** Downloads the catalog and uses it. Throws [IOException] when it cannot be read or has no voice. */
        suspend fun refresh(): Int =
            withContext(Dispatchers.IO) {
                val conn = URL(CATALOG_URL).openConnection() as HttpURLConnection
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = TIMEOUT_MS
                conn.instanceFollowRedirects = true
                try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${conn.responseCode}")
                    val bytes = conn.inputStream.use { it.readNBytes(MAX_BYTES + 1) }
                    if (bytes.size > MAX_BYTES) throw IOException("Danh mục giọng quá lớn")
                    val text = bytes.toString(Charsets.UTF_8)
                    val voices = VoiceCatalogJson.parse(text)
                    if (voices.isEmpty()) throw IOException("Danh mục giọng không có giọng nào dùng được")
                    File(context.filesDir, SAVED).writeText(text)
                    VoiceCatalog.use(voices)
                    voices.size
                } finally {
                    conn.disconnect()
                }
            }

        companion object {
            const val CATALOG_URL = "https://raw.githubusercontent.com/longquoc47krb/sachnoi/main/voices/catalog.json"
            private const val SAVED = "voice-catalog.json"
            private const val TIMEOUT_MS = 15_000
            private const val MAX_BYTES = 2 * 1024 * 1024

            /** Uses the catalog saved by the last [refresh], if any. */
            fun loadSaved(context: Context) {
                val file = File(context.filesDir, SAVED)
                if (!file.isFile) return
                val voices = runCatching { VoiceCatalogJson.parse(file.readText()) }.getOrDefault(emptyList())
                if (voices.isNotEmpty()) VoiceCatalog.use(voices)
            }
        }
    }
