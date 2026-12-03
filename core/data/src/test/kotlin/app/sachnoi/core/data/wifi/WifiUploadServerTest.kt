package app.sachnoi.core.data.wifi

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files

class WifiUploadServerTest {
    private lateinit var dir: File
    private lateinit var server: WifiUploadServer
    private var port = 0
    private val received = mutableListOf<Pair<String, ByteArray>>()

    @Before
    fun start() {
        dir = Files.createTempDirectory("wifi-test").toFile()
        server =
            WifiUploadServer("123456", dir, setOf("epub", "pdf"), maxBytes = 1000) { name, file ->
                received += name to file.readBytes()
                "Đã thêm: $name"
            }
        port = server.start(18765..18790)
    }

    @After
    fun stop() {
        server.close()
        dir.deleteRecursively()
    }

    private fun call(
        method: String,
        path: String,
        body: ByteArray? = null,
    ): Pair<Int, String> {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        if (body != null) {
            c.doOutput = true
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val text = (if (code < 400) c.inputStream else c.errorStream).readBytes().toString(Charsets.UTF_8)
        return code to text
    }

    @Test
    fun `the page is served only with the token`() {
        val (code, html) = call("GET", "/?k=123456")
        assertEquals(200, code)
        assertTrue(html.contains("Chuyển sách vào Sách Nói"))
        assertEquals(403, call("GET", "/?k=000000").first)
        assertEquals(403, call("GET", "/").first)
    }

    @Test
    fun `an uploaded book reaches the handler with its name and bytes`() {
        val data = ByteArray(500) { (it % 251).toByte() }
        val (code, message) = call("POST", "/upload?k=123456&name=Nh%C3%A0%20gi%E1%BA%A3%20kim.epub", data)
        assertEquals(200, code)
        assertEquals("Đã thêm: Nhà giả kim.epub", message)
        assertEquals("Nhà giả kim.epub", received.single().first)
        assertArrayEquals(data, received.single().second)
        // Nothing is left in the folder afterwards.
        assertTrue(dir.listFiles().orEmpty().all { it.listFiles().orEmpty().isEmpty() })
    }

    @Test
    fun `wrong token, wrong type and too large files are refused`() {
        val data = ByteArray(10)
        assertEquals(403, call("POST", "/upload?k=bad&name=a.epub", data).first)
        assertEquals(415, call("POST", "/upload?k=123456&name=a.exe", data).first)
        assertEquals(413, call("POST", "/upload?k=123456&name=a.pdf", ByteArray(2000)).first)
        assertEquals(404, call("GET", "/secret?k=123456").first)
        assertTrue(received.isEmpty())
    }

    @Test
    fun `a silent connection ends quietly and the server keeps working`() {
        val crashes = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> crashes += e }
        try {
            val quick = WifiUploadServer("123456", dir, setOf("epub"), headTimeoutMs = 150) { _, _ -> "ok" }
            val quickPort = quick.start(18800..18820)
            // A spare connection opened and never used, like a browser does.
            val idle = java.net.Socket("127.0.0.1", quickPort)
            Thread.sleep(600)
            idle.close()
            val c = URL("http://127.0.0.1:$quickPort/?k=123456").openConnection() as HttpURLConnection
            assertEquals(200, c.responseCode)
            // Closing the server also ends a connection that is still waiting.
            val waiting = java.net.Socket("127.0.0.1", quickPort)
            quick.close()
            Thread.sleep(300)
            waiting.close()
            assertTrue("uncaught: $crashes", crashes.isEmpty())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }

    @Test
    fun `a name cannot leave its folder`() {
        assertEquals("passwd.epub", WifiUploadServer.safeName("../../etc/passwd.epub"))
        assertEquals("a_b.pdf", WifiUploadServer.safeName("a:b.pdf"))
        assertEquals("sach", WifiUploadServer.safeName("  "))
    }

    @Test
    fun `a request head is read into method, path, query and headers`() {
        val r = WifiUploadServer.parseRequest("POST /upload?k=1&name=a%20b.pdf HTTP/1.1\r\nContent-Length: 5\r\n\r\n")!!
        assertEquals("POST", r.method)
        assertEquals("/upload", r.path)
        assertEquals("a b.pdf", r.query["name"])
        assertEquals("5", r.headers["content-length"])
        assertEquals(null, WifiUploadServer.parseRequest("garbage"))
    }
}
