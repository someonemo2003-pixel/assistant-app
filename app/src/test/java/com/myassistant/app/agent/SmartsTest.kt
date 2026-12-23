package com.myassistant.app.agent

import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartsTest {

    @Test fun pastReferences() {
        assertTrue(Smarts.refersToPast("فاكر المطعم اللي قلتلك عليه؟"))
        assertTrue(Smarts.refersToPast("زي ما اتفقنا امبارح"))
        assertFalse(Smarts.refersToPast("شغل منبه الساعة 7"))
    }

    @Test fun shortFollowUpUsesPreviousTurn() {
        val h = listOf(
            ChatMessage(role = Role.USER, text = "أخويا أحمد تعبان شوية"),
            ChatMessage(role = Role.ASSISTANT, text = "سلامته"),
            ChatMessage(role = Role.USER, text = "أعمله إيه؟"),
        )
        assertEquals("أخويا أحمد تعبان شوية أعمله إيه؟", Smarts.recallQuery("أعمله إيه؟", h))
        val long = "عايز أعرف أحسن طريقة أذاكر بيها للامتحان الجاي"
        assertEquals(long, Smarts.recallQuery(long, h + ChatMessage(role = Role.USER, text = long)))
    }

    @Test fun hardQuestions() {
        assertTrue(Smarts.isHardQuestion("ليه السما لونها أزرق؟"))
        assertTrue(Smarts.isHardQuestion("قارن بين الآيفون والسامسونج"))
        assertTrue(Smarts.isHardQuestion("كام 1250 * 12"))
        assertFalse(Smarts.isHardQuestion("شغل منبه"))
        assertFalse(Smarts.isHardQuestion("صباح الخير"))
    }

    @Test fun questionWordsOnlyAsWords() {
        for (t in listOf("رد عليه وقوله تمام", "شغل المكيف دلوقتي", "انهي المكالمة", "show me the photos", "ابعتله عنوان الشقة"))
            assertFalse(t, Smarts.isHardQuestion(t))
        for (t in listOf("وليه الدولار بيغلى", "إزاي أذاكر صح", "ممكن تفسرلي الحلم ده", "تقدر تقارن بينهم", "ساعدني أفسر الكلام ده", "إيه الخطة المناسبة", "قولي رأيك في الشقة",
            "أنهي موبايل أوفر", "احسبلي القسط", "how does it work",
            "أنهي الموبايلين بطاريته أقوى؟", "أنهي اللي ينفع لميزانيتي؟", "كيفية حساب الفائدة المركبة", "لو سبت الشغل هيحصلي إيه", "عايز المقارنة بينهم",
            "What are the differences between WiFi 5 and WiFi 6?", "help me with planning my week", "بِيحلّل البيانات إزاي"))
            assertTrue(t, Smarts.isHardQuestion(t))
    }

    @Test fun multiStep() {
        assertTrue(Smarts.isMultiStep("افتح واتساب وابعت لأحمد إني جاي"))
        assertTrue(Smarts.isMultiStep("سجل مصروف 50 وبعدين قولي صرفت كام"))
        assertFalse(Smarts.isMultiStep("كلم أحمد"))
    }

    @Test fun guidanceAddsOnlyWhatFits() {
        assertFalse(Smarts.guidance("كلم أحمد").contains("several parts"))
        assertTrue(Smarts.guidance("ليه الدولار بيغلى؟").contains("real thinking"))
    }

    @Test fun webRequests() {
        assertTrue(Smarts.isWebRequest("افتحلي موقع جوميا"))
        assertTrue(Smarts.isWebRequest("ادخل على amazon.com ودوّر على سماعة"))
        assertFalse(Smarts.isWebRequest("ليه السما زرقا"))
        assertFalse(Smarts.isWebRequest("ابعت إيميل لـ sara@example.com وقولها الاجتماع اتأجل"))
        assertTrue(Smarts.isWebRequest("افتح example.com وابعت اللينك لـ sara@example.org"))
    }

    @Test fun emailAddressesSayNothingAboutTheRequest() {
        assertFalse(Smarts.isHardQuestion("ابعت إيميل لـ plan@example.com وقولهم تمام"))
        assertEquals("ابعت لـ   تمام", Smarts.withoutEmails("ابعت لـ how.to+x@mail.example.com تمام"))
        val long = "a".repeat(200_000) // read once: with backtracking this takes minutes
        assertEquals("$long@", Smarts.withoutEmails("$long@"))
        assertEquals("$long @", Smarts.withoutEmails("$long @"))
    }

    @Test fun recoveryEscalates() {
        assertTrue(Smarts.recoveryHint(1).contains("another way"))
        assertTrue(Smarts.recoveryHint(3).contains("Stop retrying"))
    }
}
