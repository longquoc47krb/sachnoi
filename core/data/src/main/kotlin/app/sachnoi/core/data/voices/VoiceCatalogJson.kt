package app.sachnoi.core.data.voices

import org.json.JSONArray
import org.json.JSONObject

/**
 * The online voice catalog: one JSON file listing the voice packs (see `voices/catalog.json` in the
 * repository). A voice entry that is not usable is skipped, never the whole catalog:
 *
 * ```
 * {"version": 1, "voices": [
 *   {"dir": "user-lac-phi", "name": "Lạc Phi (nữ)", "description": "…", "minRamGb": 4, "cores": 6,
 *    "license": "…", "commercial": false,
 *    "files": [{"name": "tokens.txt", "url": "https://…", "size": 921, "sha256": "…"}]}
 * ]}
 * ```
 */
object VoiceCatalogJson {
    private val DIR = Regex("""[A-Za-z0-9][A-Za-z0-9._-]{0,80}""")
    private val FILE = Regex("""[A-Za-z0-9][A-Za-z0-9._ -]{0,100}""")
    private val SHA256 = Regex("""[0-9a-f]{64}""")
    private const val DEFAULT_RAM_GB = 4
    private const val DEFAULT_CORES = 4

    /** The usable voices of [text]; empty when it is not a catalog. */
    fun parse(text: String): List<VoicePackage> {
        val voices =
            runCatching { JSONObject(text).optJSONArray("voices") }.getOrNull() ?: return emptyList()
        val seen = mutableSetOf<String>()
        return (0 until voices.length())
            .mapNotNull { voices.optJSONObject(it)?.let(::voice) }
            .filter { seen.add(it.dirName) }
    }

    private fun voice(o: JSONObject): VoicePackage? {
        val dir = o.optString("dir")
        val name = o.optString("name").trim()
        if (!DIR.matches(dir) || name.isEmpty()) return null
        val files = o.optJSONArray("files")?.let(::files)?.takeIf { it.isNotEmpty() } ?: return null
        // The model and its tokens are what a voice cannot work without.
        if (files.none { it.name.endsWith(".onnx") } || files.none { it.name == "tokens.txt" }) return null
        return VoicePackage(
            voiceId = "piper:$dir",
            dirName = dir,
            displayName = name,
            description = o.optString("description"),
            files = files,
            minRamGb = o.optInt("minRamGb", DEFAULT_RAM_GB),
            recommendedCores = o.optInt("cores", DEFAULT_CORES),
            license = o.optString("license"),
            commercialUse = o.optBoolean("commercial", false),
        )
    }

    private fun files(array: JSONArray): List<RemoteFile>? {
        val out = mutableListOf<RemoteFile>()
        for (i in 0 until array.length()) {
            val f = array.optJSONObject(i) ?: return null
            val file =
                RemoteFile(
                    name = f.optString("name"),
                    url = f.optString("url"),
                    sizeBytes = f.optLong("size"),
                    sha256 = f.optString("sha256").lowercase(),
                )
            // Names become files in the voice folder: no paths. Downloads must be encrypted and checkable.
            val ok =
                FILE.matches(file.name) &&
                    ".." !in file.name &&
                    file.url.startsWith("https://") &&
                    file.sizeBytes > 0 &&
                    SHA256.matches(file.sha256)
            if (!ok) return null
            out += file
        }
        return out.takeIf { names -> names.map { it.name }.toSet().size == names.size }
    }
}
