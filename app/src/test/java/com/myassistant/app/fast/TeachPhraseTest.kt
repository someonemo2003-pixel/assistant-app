package com.myassistant.app.fast

import com.myassistant.app.fast.TeachPhrase.Lesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeachPhraseTest {
    @Test fun explicitAndImplicitActions() {
        assertEquals(Lesson("وضع النوم", "منبه 7 الصبح"), TeachPhrase.parse("لما أقول وضع النوم اعمل منبه 7 الصبح"))
        assertEquals(Lesson("يلا", "افتح يوتيوب"), TeachPhrase.parse("لما اقولك يلا افتح يوتيوب"))
        assertEquals(Lesson("استراحة", "تايمر خمس دقايق"), TeachPhrase.parse("لما أقول «استراحة» خلّيك تعمل تايمر خمس دقايق"))
        assertEquals(Lesson("خلاص", "صليت العصر"), TeachPhrase.parse("خلاص يعني صليت العصر"))
        assertEquals(Lesson("فوقني بدري", "منبه ٧"), TeachPhrase.parse("علّمتك: فوقني بدري = منبه ٧"))
    }

    @Test fun knownSuffixMayHaveSeveralWords() {
        val lesson = TeachPhrase.parse("لما اقولك خلاص كده وضع النوم") { it == "وضع النوم" }
        assertEquals(Lesson("خلاص كده", "وضع النوم"), lesson)
    }

    @Test fun rejectsMissingOrUnclearLessons() {
        assertNull(TeachPhrase.parse("النهارده الجو حلو"))
        assertNull(TeachPhrase.parse("لما أقول وضع النوم"))
        assertNull(TeachPhrase.parse("لما أقول " + "س".repeat(61) + " اعمل منبه ٧"))
        assertNull(TeachPhrase.parse("علّمتك: نام = "))
        // everyday "يعني" is not a lesson
        assertNull(TeachPhrase.parse("انا تعبان يعني مش هقدر"))
        assertFalse(TeachPhrase.looksLikeLesson("ابعت لأحمد على الواتس قوله يعني هتأخر"))
        assertFalse(TeachPhrase.looksLikeLesson("هو انت مش فاهم يعني صحيني 7"))
    }

    @Test fun onlyOneActionCanBecomeAShortcut() {
        assertTrue(TeachPhrase.multipleActions("منبه ٧ ومنبه ٨"))
        assertTrue(TeachPhrase.multipleActions("افتح واتساب وبعدين شغّل يوتيوب"))
        assertFalse(TeachPhrase.multipleActions("تايمر خمسة وعشرين دقيقة"))
    }

    @Test fun explicitSaveIsShortAndExact() {
        for (text in listOf("احفظها", "اتعلّمها", "خلّيها اختصار", "احفظ دي", "كده صح، اتعلمها")) {
            assertTrue(TeachPhrase.saveLast(text))
        }
        assertFalse(TeachPhrase.saveLast("احفظ دي في الملاحظات عشان أرجعلها تاني"))
    }
}
