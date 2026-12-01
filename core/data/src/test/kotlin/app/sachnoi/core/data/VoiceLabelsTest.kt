package app.sachnoi.core.data

import app.sachnoi.core.data.voices.VoiceGender
import app.sachnoi.core.data.voices.VoiceLabels
import app.sachnoi.core.data.voices.VoiceRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceLabelsTest {
    @Test
    fun `gender and region, or gender alone, are read from the name`() {
        VoiceLabels.guess("piper:x#0", "Ngọc Lan (nữ Bắc)").let {
            assertEquals(VoiceGender.FEMALE, it.gender)
            assertEquals(VoiceRegion.NORTH, it.region)
        }
        VoiceLabels.guess("piper:x#4", "Yến Nhi (nữ Nam)").let {
            assertEquals(VoiceGender.FEMALE, it.gender)
            assertEquals(VoiceRegion.SOUTH, it.region)
        }
        VoiceLabels.guess("piper:gia-hieu#0", "Gia Hiếu (nam)").let {
            assertEquals(VoiceGender.MALE, it.gender)
            assertNull(it.region)
        }
        VoiceLabels.guess("piper:lac-phi#0", "Lạc Phi (nữ)").let {
            assertEquals(VoiceGender.FEMALE, it.gender)
            assertNull(it.region)
        }
        VoiceLabels.guess("piper:x", "Lạc Phi").let {
            assertNull(it.gender)
            assertNull(it.region)
        }
    }
}
