package app.sachnoi.core.data

import app.sachnoi.core.model.PauseSettings
import app.sachnoi.core.model.PauseType
import app.sachnoi.core.model.VoiceProfile
import org.json.JSONArray
import org.json.JSONObject

/** Saved voice setups stored as one JSON array; unreadable entries are dropped, never crash. */
internal object VoiceProfiles {
    fun decode(json: String?): List<VoiceProfile> {
        if (json.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            runCatching {
                val o = array.getJSONObject(i)
                val pauses = o.optJSONObject("pauses") ?: JSONObject()
                VoiceProfile(
                    name = o.getString("name"),
                    voiceId = o.getString("voice"),
                    speed = o.optDouble("speed", 1.0).toFloat(),
                    pitch = o.optDouble("pitch", 1.0).toFloat(),
                    volume = o.optDouble("volume", 1.0).toFloat(),
                    expressiveness = o.optInt("expressiveness", 1),
                    autoLanguage = o.optBoolean("autoLanguage", true),
                    englishVoiceId = o.optString("englishVoice", "en:default"),
                    vietnamizeEnglish = o.optBoolean("vietnamizeEnglish", true),
                    englishPhonemes = o.optBoolean("englishPhonemes", false),
                    pauses =
                        PauseSettings(
                            ms =
                                PauseType.entries
                                    .filter { pauses.has(it.name) }
                                    .associateWith { pauses.getInt(it.name) },
                            innerPauses = o.optBoolean("innerPauses", false),
                        ),
                )
            }.getOrNull()
        }
    }

    fun encode(list: List<VoiceProfile>): String =
        JSONArray(
            list.map { p ->
                JSONObject()
                    .put("name", p.name)
                    .put("voice", p.voiceId)
                    .put("speed", p.speed.toDouble())
                    .put("pitch", p.pitch.toDouble())
                    .put("volume", p.volume.toDouble())
                    .put("expressiveness", p.expressiveness)
                    .put("autoLanguage", p.autoLanguage)
                    .put("englishVoice", p.englishVoiceId)
                    .put("vietnamizeEnglish", p.vietnamizeEnglish)
                    .put("englishPhonemes", p.englishPhonemes)
                    .put("innerPauses", p.pauses.innerPauses)
                    .put("pauses", JSONObject(PauseType.entries.associate { it.name to p.pauses[it] }))
            },
        ).toString()
}
