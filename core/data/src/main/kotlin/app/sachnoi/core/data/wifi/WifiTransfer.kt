package app.sachnoi.core.data.wifi

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import app.sachnoi.core.data.ImportResult
import app.sachnoi.core.data.LibraryRepository
import app.sachnoi.core.model.BookFormat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.Inet4Address
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

/** "Chuyển sách qua Wi‑Fi": whether the server is on, where to open it, and what has arrived. */
data class WifiTransferState(
    val running: Boolean = false,
    /** Full address with its code, e.g. "http://192.168.1.5:8765/?k=482913". */
    val address: String? = null,
    val error: String? = null,
    val results: List<ImportResult> = emptyList(),
)

/**
 * Turns the upload server on and off and imports what arrives. It runs only while the reader has it
 * on (the Nhập sách screen), at an address on the local Wi‑Fi with a code the computer must use.
 */
@Singleton
class WifiTransfer
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val library: LibraryRepository,
    ) {
        private val _state = MutableStateFlow(WifiTransferState())
        val state: StateFlow<WifiTransferState> = _state.asStateFlow()
        private var server: WifiUploadServer? = null

        fun start() {
            if (server != null) return
            val ip = lanAddress()
            if (ip == null) {
                _state.value = WifiTransferState(error = "Hãy kết nối Wi‑Fi (cùng mạng với máy tính) rồi bật lại.")
                return
            }
            val token = "%06d".format(SecureRandom().nextInt(TOKEN_RANGE))
            val extensions =
                BookFormat.entries
                    .flatMap { it.extensions }
                    .map { it.lowercase() }
                    .toSet()
            val s =
                WifiUploadServer(
                    token,
                    File(context.cacheDir, "wifi"),
                    extensions,
                ) { name, file -> receive(name, file) }
            try {
                val port = s.start()
                server = s
                _state.value = WifiTransferState(running = true, address = "http://$ip:$port/?k=$token")
            } catch (e: java.io.IOException) {
                s.close()
                _state.value = WifiTransferState(error = "Không mở được cổng nhận file: ${e.message}")
            }
        }

        fun stop() {
            server?.close()
            server = null
            _state.update { it.copy(running = false, address = null) }
        }

        /** Imports one uploaded file (on the server's thread, one at a time) and returns what to tell the computer. */
        private fun receive(
            name: String,
            file: File,
        ): String {
            val result =
                synchronized(this) {
                    runBlocking { library.importBooks(listOf(Uri.fromFile(file))).first() }
                }
            _state.update { it.copy(results = it.results + result) }
            return when (result) {
                is ImportResult.Added -> "Đã thêm vào thư viện"
                is ImportResult.AlreadyInLibrary -> "Sách đã có trong thư viện"
                is ImportResult.Failed -> "Không thêm được: ${result.reason}"
            }
        }

        /** The phone's IPv4 address on the local network (a private address), or null without Wi‑Fi. */
        private fun lanAddress(): String? {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val props = cm.getLinkProperties(cm.activeNetwork ?: return null) ?: return null
            return props.linkAddresses
                .map { it.address }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
        }

        private companion object {
            const val TOKEN_RANGE = 1_000_000
        }
    }
