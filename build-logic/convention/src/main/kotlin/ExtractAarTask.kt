import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Downloads a prebuilt AAR that is not published to Maven (e.g. sherpa-onnx from GitHub
 * Releases), verifies its SHA-256 and extracts `classes.jar` and `jni/` so a library module
 * can use them (AGP does not allow local .aar dependencies in library modules).
 */
@CacheableTask
abstract class ExtractAarTask : DefaultTask() {
    @get:Input abstract val url: Property<String>

    @get:Input abstract val sha256: Property<String>

    /** Download cache shared across builds (not a task input: content is pinned by [sha256]). */
    @get:Internal abstract val cacheFile: RegularFileProperty

    @get:OutputFile abstract val classesJar: RegularFileProperty

    @get:OutputDirectory abstract val jniDir: DirectoryProperty

    @TaskAction
    fun extract() {
        val aar = cacheFile.get().asFile
        if (!aar.exists() || aar.sha256() != sha256.get()) {
            aar.parentFile.mkdirs()
            logger.lifecycle("Downloading ${url.get()}")
            val tmp = File(aar.parentFile, aar.name + ".part")
            URI(url.get()).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            val actual = tmp.sha256()
            if (actual != sha256.get()) {
                tmp.delete()
                throw GradleException("SHA-256 mismatch for ${url.get()}: expected ${sha256.get()}, got $actual")
            }
            if (!tmp.renameTo(aar)) {
                tmp.copyTo(aar, overwrite = true)
                tmp.delete()
            }
        }

        val jni = jniDir.get().asFile.apply { deleteRecursively() }
        ZipFile(aar).use { zip ->
            for (entry in zip.entries()) {
                if (entry.isDirectory) continue
                val target =
                    when {
                        entry.name == "classes.jar" -> classesJar.get().asFile
                        entry.name.startsWith("jni/") -> File(jni, entry.name.removePrefix("jni/"))
                        else -> null
                    } ?: continue
                target.parentFile.mkdirs()
                zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
            }
        }
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
