package com.myassistant.app.fast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InContextTest {
    @Test fun an_agreement_or_a_pointer_means_nothing_by_itself() {
        listOf("اه", "أيوه", "تمام يا نوفا", "لأ", "ماشي اعملها", "التاني", "ده", "7", "٧", "ok", "Yes!").forEach { assertTrue(it, InContext.only(it)) }
    }

    @Test fun a_whole_request_stands_by_itself() {
        listOf("هات الواتس", "افتح التاني في القايمة", "كمل الفيلم", "صحيني 7", "شوف رصيدي في البنك", "", "؟").forEach { assertFalse(it, InContext.only(it)) }
    }

    @Test fun a_short_reply_to_a_question_leans_on_it() {
        assertTrue(InContext.answers("يوتيوب", "أفتحلك إيه؟"))
        assertTrue(InContext.answers("الساعة 7", "أصحيك الساعة كام؟ "))
        assertTrue(InContext.answers("youtube", "Which app?"))
        assertFalse(InContext.answers("يوتيوب", "تمام، خلصت."))
        assertFalse(InContext.answers("افتحلي قايمة الأغاني بتاعتي في يوتيوب", "تحب حاجة تانية؟"))
        assertFalse(InContext.answers("هات الواتس", ""))
    }
}
