package app.sachnoi.core.data.voices

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

enum class VoiceGender(
    val label: String,
) {
    FEMALE("Nữ"),
    MALE("Nam"),
}

enum class VoiceRegion(
    val label: String,
) {
    NORTH("Bắc"),
    CENTRAL("Trung"),
    SOUTH("Nam"),
}

/** What the user calls a voice and how it is classified; null fields fall back to [guess]. */
data class VoiceLabel(
    val name: String? = null,
    val gender: VoiceGender? = null,
    val region: VoiceRegion? = null,
)

/**
 * User names and classes (gender, region) of voices, keyed by voice id. Stored as small JSON
 * values in SharedPreferences; exposed as a flow so lists update right after an edit.
 */
@Singleton
class VoiceLabels
    @Inject
    constructor(
        @param:ApplicationContext context: Context,
    ) {
        private val prefs = context.getSharedPreferences("voice_labels", Context.MODE_PRIVATE)
        private val _labels = MutableStateFlow(load())

        val labels: StateFlow<Map<String, VoiceLabel>> = _labels.asStateFlow()

        /** The label of [voiceId]: what the user set, completed by a guess from [defaultName]. */
        fun labelOf(
            voiceId: String,
            defaultName: String,
        ): VoiceLabel {
            val set = _labels.value[voiceId]
            val guessed = guess(voiceId, defaultName)
            return VoiceLabel(
                name = set?.name?.takeIf { it.isNotBlank() } ?: defaultName,
                gender = set?.gender ?: guessed.gender,
                region = set?.region ?: guessed.region,
            )
        }

        fun set(
            voiceId: String,
            label: VoiceLabel,
        ) {
            val json =
                JSONObject().apply {
                    label.name?.takeIf { it.isNotBlank() }?.let { put("n", it.trim()) }
                    label.gender?.let { put("g", it.name) }
                    label.region?.let { put("r", it.name) }
                }
            prefs.edit().putString(voiceId, json.toString()).apply()
            _labels.value = _labels.value + (voiceId to label)
        }

        fun remove(voiceIdPrefix: String) {
            val gone = _labels.value.keys.filter { it == voiceIdPrefix || it.startsWith("$voiceIdPrefix#") }
            prefs.edit().apply { gone.forEach(::remove) }.apply()
            _labels.value = _labels.value - gone.toSet()
        }

        private fun load(): Map<String, VoiceLabel> =
            prefs.all
                .mapNotNull { (id, value) ->
                    val json = runCatching { JSONObject(value as String) }.getOrNull() ?: return@mapNotNull null
                    id to
                        VoiceLabel(
                            name = json.optString("n").takeIf { it.isNotBlank() },
                            gender = json.optString("g").let { g -> VoiceGender.entries.firstOrNull { it.name == g } },
                            region = json.optString("r").let { r -> VoiceRegion.entries.firstOrNull { it.name == r } },
                        )
                }.toMap()

        companion object {
            private val TAGS = Regex("""\((nam|nữ)(?:\s+(bắc|trung|nam))?\)""", RegexOption.IGNORE_CASE)

            /**
             * Gender and region read from a name such as "Ngọc Lan (nữ Bắc)" or "Quang Huy (nam Bắc)",
             * gender alone from "Gia Hiếu (nam)" (the first word is always the gender), and known
             * voices (VAIS-1000: female, northern).
             */
            fun guess(
                voiceId: String,
                name: String,
            ): VoiceLabel {
                if (voiceId ==
                    VoiceCatalog.VAIS1000_MEDIUM.voiceId
                ) {
                    return VoiceLabel(gender = VoiceGender.FEMALE, region = VoiceRegion.NORTH)
                }
                val m = TAGS.find(name) ?: return VoiceLabel()
                val gender = if (m.groupValues[1].lowercase() == "nữ") VoiceGender.FEMALE else VoiceGender.MALE
                val region =
                    when (m.groupValues[2].lowercase()) {
                        "bắc" -> VoiceRegion.NORTH
                        "trung" -> VoiceRegion.CENTRAL
                        "nam" -> VoiceRegion.SOUTH
                        else -> null
                    }
                return VoiceLabel(gender = gender, region = region)
            }
        }
    }
