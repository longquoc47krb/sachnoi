package app.sachnoi.core.data.wifi

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.BindException
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

/**
 * A tiny HTTP server for "Chuyển sách qua Wi‑Fi": a page to drop book files on, and an upload address
 * that stores each file in [tempDir] and hands it to [onFile] (which imports it and returns the message
 * to show next to the file). Every request must carry [token] (the address the app shows includes it),
 * so another device on the Wi‑Fi cannot send files without it. Only the main page and `/upload` exist.
 */
class WifiUploadServer(
    private val token: String,
    private val tempDir: File,
    private val extensions: Set<String>,
    private val maxBytes: Long = MAX_BYTES,
    /** How long a connection may stay silent before its request starts (browsers open spare ones). */
    private val headTimeoutMs: Int = HEAD_TIMEOUT_MS,
    private val onFile: (name: String, file: File) -> String,
) : Closeable {
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    /** Connections being served, closed with the server so none outlives it. */
    private val open =
        java.util.concurrent.ConcurrentHashMap
            .newKeySet<Socket>()

    @Volatile private var closed = false

    /** Starts listening on the first free port of [ports] and returns it. */
    fun start(ports: IntRange = DEFAULT_PORTS): Int {
        var last: BindException? = null
        for (port in ports) {
            try {
                server = ServerSocket(port, BACKLOG)
                break
            } catch (e: BindException) {
                last = e
            }
        }
        val s = server ?: throw last ?: BindException("No free port")
        tempDir.mkdirs()
        Thread({ acceptLoop(s) }, "wifi-upload").apply { isDaemon = true }.start()
        return s.localPort
    }

    override fun close() {
        closed = true
        runCatching { server?.close() }
        open.forEach { runCatching { it.close() } }
        pool.shutdownNow()
        tempDir.listFiles()?.forEach { it.delete() }
    }

    private fun acceptLoop(s: ServerSocket) {
        while (!closed) {
            val socket = runCatching { s.accept() }.getOrNull() ?: break
            open += socket
            runCatching { pool.execute { serve(socket) } }.onFailure {
                open -= socket
                runCatching { socket.close() }
            }
        }
    }

    /**
     * Serves one connection. Whatever goes wrong on it (a spare connection a browser never used, a reset,
     * a timeout) ends that connection only: an error here must never reach the app.
     */
    private fun serve(socket: Socket) {
        try {
            socket.use(::handle)
        } catch (e: Exception) {
            // A broken or silent connection: nothing to tell anyone.
        } finally {
            open -= socket
        }
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = headTimeoutMs
        val input = BufferedInputStream(socket.getInputStream())
        val out = socket.getOutputStream()
        val head = readHead(input) ?: return respond(out, 400, "Yêu cầu không hợp lệ")
        val request = parseRequest(head) ?: return respond(out, 400, "Yêu cầu không hợp lệ")
        socket.soTimeout = READ_TIMEOUT_MS // the file itself may take a while
        if (request.query["k"] != token) return respond(out, 403, "Thiếu hoặc sai mã trong địa chỉ")
        when {
            request.method == "GET" && request.path == "/" -> respond(out, 200, PAGE, "text/html; charset=utf-8")
            request.method == "POST" && request.path == "/upload" -> upload(request, input, out)
            else -> respond(out, 404, "Không có trang này")
        }
    }

    private fun upload(
        request: Request,
        input: InputStream,
        out: OutputStream,
    ) {
        val name = safeName(request.query["name"].orEmpty())
        if (name.substringAfterLast('.', "").lowercase() !in extensions) {
            return respond(out, 415, "Chưa hỗ trợ định dạng này")
        }
        val length =
            request.headers["content-length"]?.toLongOrNull() ?: return respond(out, 411, "Thiếu kích thước file")
        if (length <= 0) return respond(out, 400, "File rỗng")
        if (length > maxBytes) return respond(out, 413, "File quá lớn (tối đa ${maxBytes / MB} MB)")
        // A folder of its own per upload: two files with the same name never meet.
        val dir = File(tempDir, System.nanoTime().toString()).apply { mkdirs() }
        val file = File(dir, name)
        try {
            file.outputStream().use { sink ->
                val buf = ByteArray(BUFFER)
                var left = length
                while (left > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) return respond(out, 400, "Kết nối bị ngắt giữa chừng")
                    sink.write(buf, 0, n)
                    left -= n
                }
            }
            val message = onFile(name, file)
            // The temporary copy goes before the answer, so nothing is left behind once the computer sees "done".
            dir.deleteRecursively()
            respond(out, 200, message)
        } catch (e: java.io.IOException) {
            runCatching { respond(out, 500, "Lỗi khi nhận file: ${e.message}") }
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun respond(
        out: OutputStream,
        status: Int,
        body: String,
        type: String = "text/plain; charset=utf-8",
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = REASONS[status] ?: "OK"
        val head =
            "HTTP/1.1 $status $reason\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        runCatching {
            out.write(head.toByteArray(Charsets.US_ASCII))
            out.write(bytes)
            out.flush()
        }
    }

    /** The request line and headers, up to the blank line (null when it is too long or cut). */
    private fun readHead(input: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < MAX_HEAD) {
            val b = input.read()
            if (b < 0) return null
            sb.append(b.toChar())
            if (sb.endsWith("\r\n\r\n")) return sb.toString()
        }
        return null
    }

    data class Request(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
    )

    companion object {
        val DEFAULT_PORTS = 8765..8775
        const val MAX_BYTES = 600L * 1024 * 1024
        private const val MB = 1024 * 1024
        private const val BACKLOG = 8
        private const val BUFFER = 64 * 1024
        private const val MAX_HEAD = 16 * 1024
        private const val READ_TIMEOUT_MS = 60_000
        private const val HEAD_TIMEOUT_MS = 15_000
        private val REASONS =
            mapOf(
                200 to "OK",
                400 to "Bad Request",
                403 to "Forbidden",
                404 to "Not Found",
                411 to "Length Required",
                413 to "Payload Too Large",
                415 to "Unsupported Media Type",
                500 to "Internal Server Error",
            )

        /** Method, path, query and (lower-case) headers of a request head; null if it is not HTTP. */
        fun parseRequest(head: String): Request? {
            val lines = head.split("\r\n").filter { it.isNotEmpty() }
            val first = lines.firstOrNull()?.split(' ') ?: return null
            if (first.size < 3 || !first[2].startsWith("HTTP/")) return null
            val target = first[1]
            val path = target.substringBefore('?')
            val query =
                target
                    .substringAfter('?', "")
                    .split('&')
                    .filter { it.contains('=') }
                    .associate { p ->
                        val key = URLDecoder.decode(p.substringBefore('='), "UTF-8")
                        key to URLDecoder.decode(p.substringAfter('='), "UTF-8")
                    }
            val headers =
                lines
                    .drop(1)
                    .filter { it.contains(':') }
                    .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
            return Request(first[0], path, query, headers)
        }

        /** A file name that cannot leave its folder or break the file system (no path, no odd characters). */
        fun safeName(raw: String): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
            val clean = base.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_").take(MAX_NAME)
            return clean.ifBlank { "sach" }
        }

        private const val MAX_NAME = 120

        /** The page the computer opens: drop files, see how each one went. */
        private val PAGE =
            """
            <!doctype html><html lang="vi"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1"><title>Sách Nói: chuyển sách</title>
            <style>
            body{font-family:system-ui,sans-serif;max-width:640px;margin:32px auto;padding:0 16px;color:#222}
            #drop{border:2px dashed #6d4aff;border-radius:16px;padding:40px 16px;text-align:center;background:#f6f4ff}
            #drop.over{background:#e9e4ff}button{font-size:16px;padding:8px 18px;border-radius:8px;margin-top:12px}
            li{margin:8px 0;word-break:break-all}small{color:#666}
            </style></head><body>
            <h1>Chuyển sách vào Sách Nói</h1>
            <div id="drop">Kéo thả file sách vào đây<br><small>EPUB, PDF, MOBI, AZW3, DOCX, TXT, HTML</small><br>
            <button onclick="pick.click()">Chọn file…</button></div>
            <input type="file" id="pick" multiple hidden>
            <ul id="list"></ul>
            <p><small>Giữ màn hình điện thoại sáng và mở trang Nhập sách trong lúc chuyển.</small></p>
            <script>
            const k=new URLSearchParams(location.search).get('k')||'';
            function up(f){const li=document.createElement('li');li.textContent=f.name+': đang gửi…';list.append(li);
            const x=new XMLHttpRequest();
            x.open('POST','/upload?k='+encodeURIComponent(k)+'&name='+encodeURIComponent(f.name));
            x.upload.onprogress=e=>{if(e.lengthComputable)li.textContent=f.name+': '+Math.round(e.loaded*100/e.total)+'%'};
            x.onload=()=>{li.textContent=f.name+': '+x.responseText};
            x.onerror=()=>{li.textContent=f.name+': lỗi kết nối'};x.send(f)}
            function add(fs){[...fs].forEach(up)}
            drop.ondragover=e=>{e.preventDefault();drop.classList.add('over')};
            drop.ondragleave=()=>drop.classList.remove('over');
            drop.ondrop=e=>{e.preventDefault();drop.classList.remove('over');add(e.dataTransfer.files)};
            pick.onchange=()=>{add(pick.files);pick.value=''};
            </script></body></html>
            """.trimIndent()
    }
}
