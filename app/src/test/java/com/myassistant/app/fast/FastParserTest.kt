package com.myassistant.app.fast

import com.myassistant.app.fast.LocalIntent.Alarm
import com.myassistant.app.fast.LocalIntent.AskDate
import com.myassistant.app.fast.LocalIntent.AskTime
import com.myassistant.app.fast.LocalIntent.OpenApp
import com.myassistant.app.fast.LocalIntent.Remember
import com.myassistant.app.fast.LocalIntent.Timer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FastParserTest {

    private fun p(s: String) = FastParser.parse(s)

    @Test fun alarms() {
        assertEquals(Alarm(7, 0), p("صحيني الساعة 7"))
        assertEquals(Alarm(7, 0), p("صحّيني بكرة الساعة ٧ الصبح"))
        assertEquals(Alarm(6, 30), p("منبه 6 ونص"))
        assertEquals(Alarm(21, 15), p("نبهني الساعة 9 وربع بالليل"))
        assertEquals(Alarm(7, 45), p("صحيني 8 الا ربع"))
        assertEquals(Alarm(6, 10), p("منبه 6 و 10"))
        assertEquals(Alarm(22, 30), p("منبه 22:30"))
        assertEquals(Alarm(7, 0), p("صحيني الساعة سبعة"))
        assertEquals(Alarm(13, 0), p("منبه الساعة 1 الضهر"))
        assertEquals(Alarm(7, 0), p("صحيني الساعة السابعة"))
    }

    @Test fun egyptianNumberWords() {
        assertEquals(Alarm(7, 0), p("صحيني الساعة سبعة"))
        // the actions of the lessons in TeachPhraseTest resolve to one rule each
        assertEquals(Alarm(7, 0), p("منبه 7 الصبح"))
        assertEquals(OpenApp(listOf("YouTube", "يوتيوب")), p("افتح يوتيوب"))
        assertEquals(Alarm(7, 30), p("صحيني سبعة ونص"))
        assertEquals(Timer(300), p("تايمر خمس دقايق"))
        assertEquals(Timer(1500), p("خمسة وعشرين دقيقة"))
        assertEquals(Timer(1500), p("تايمر خمسة و عشرين دقيقة"))
        assertEquals(Timer(18), p("نبهني بعد تمنتاشر ثانية"))
        assertEquals(LocalIntent.Habit("reading", 14.0, "pages"), p("قريت أربعتاشر صفحة"))
        assertEquals(LocalIntent.Habit("water", 3.0, "cups"), p("شربت تلات كوبايات"))
        assertEquals(listOf("8"), FastParser.numbers("صحيني تمانية"))
        assertEquals(listOf("25"), FastParser.numbers("خمسة وعشرين دقيقة"))
        assertEquals(FastParser.numbers("منبه ٢"), FastParser.numbers("منبه إتنين"))
        assertTrue(FastParser.numbers("صحيني 7") != FastParser.numbers("صحيني تمانية"))
    }

    @Test fun ordinaryAndQuotedWordsStayIntact() {
        assertNull(p("ست البيت"))
        assertEquals("ست البيت", FastParser.numberWords("ست البيت"))
        assertEquals("كل واحد ليه رأي", FastParser.numberWords("كل واحد ليه رأي"))
        assertEquals("صحيني سبعه", FastParser.phraseKey("صحيني سبعة"))
        assertEquals("قولي «صحيني سبعة» بعد 5 دقايق", FastParser.numberWords("قولي «صحيني سبعة» بعد خمس دقايق"))
        assertEquals(emptyList<String>(), FastParser.numbers("اكتب \"تايمر خمس دقايق\""))
        assertEquals(Remember("معادي بعد سبع ساعات"), p("افتكر إن معادي بعد سبع ساعات"))
        assertNull(p("الفيلم مدته خمسة وعشرين دقيقة"))
    }

    @Test fun timers() {
        assertEquals(Timer(600), p("تايمر 10 دقايق"))
        assertEquals(Timer(600), p("اعمل مؤقت عشر دقايق"))
        assertEquals(Timer(1800), p("تايمر نص ساعة"))
        assertEquals(Timer(5400), p("مؤقت ساعة ونص"))
        assertEquals(Timer(120), p("تايمر دقيقتين"))
        assertEquals(Timer(300), p("تايمر 5"))
        assertEquals(Timer(900), p("نبهني بعد ربع ساعة"))
        assertEquals(Timer(330), p("تايمر 5 دقايق و 30 ثانية"))
    }

    @Test fun apps() {
        assertEquals(OpenApp(listOf("YouTube", "يوتيوب")), p("افتح يوتيوب"))
        assertEquals(OpenApp(listOf("WhatsApp", "الواتس")), p("افتحلي الواتس"))
        assertEquals(OpenApp(listOf("Camera", "الكاميرا")), p("افتح لي الكاميرا"))
        assertEquals(OpenApp(listOf("Shazam")), p("افتح Shazam"))
        assertNull(p("شغل اغنية عمرو دياب"))
    }

    @Test fun health() {
        assertEquals(LocalIntent.Places("today"), p("وريني أنا مشيت فين النهارده"))
        assertEquals(LocalIntent.Places("yesterday"), p("ارسملي الخريطة بتاعة امبارح"))
        assertEquals(LocalIntent.SavePlace("الجامعة"), p("سجل المكان ده باسم الجامعة"))
        assertEquals(LocalIntent.Prayed("asr"), p("صليت العصر"))
        assertEquals(LocalIntent.Prayed(null), p("صليت"))
        assertEquals(LocalIntent.PrayerTime("maghrib", true), p("فاضل قد ايه على المغرب"))
        assertEquals(LocalIntent.Habit("reading", 5.0, "pages"), p("قريت 5 صفحات"))
        assertEquals(LocalIntent.Habit("study", 120.0, "minutes"), p("ذاكرت ساعتين"))
        assertEquals(LocalIntent.Habit("water", 2.0, "cups"), p("شربت كوبايتين مية"))
    }

    @Test fun walking() {
        assertEquals(LocalIntent.Habit("walking", 60.0, "minutes"), p("مشيت ساعة"))
        assertEquals(LocalIntent.Habit("walking", 30.0, "minutes"), p("اتمشيت نص ساعة النهارده"))
        assertEquals(LocalIntent.Habit("walking", 90.0, "minutes"), p("مشيت ساعة ونص"))
        assertNull(p("مشيت كام ساعة؟")) // asks, it doesn't log
        assertNull(p("مشيت من ساعة")) // left an hour ago
        assertNull(p("مشيت ساعة امبارح")) // not today's
        assertNull(p("ذاكرت ساعتين امبارح"))
        assertEquals(LocalIntent.Places("today"), p("مشيت فين"))
    }

    @Test fun streaks() {
        assertEquals(LocalIntent.Streaks, p("الستريكات"))
        assertEquals(LocalIntent.Streaks, p("الستريك بتاعي كام؟"))
        assertEquals(LocalIntent.Streaks, p("وريني الستريكات بتاعتي"))
        assertEquals(LocalIntent.Streaks, p("streak"))
        assertEquals(LocalIntent.Streaks, p("ستريكس"))
        // starting, changing or stopping one needs the big brain, and is never saved as a fact
        assertNull(p("عاوزك تعملى streak يوميا لعدد من الاشياء و تحفظهم"))
        assertNull(p("احفظ ستريك المشي ساعة كل يوم"))
        assertNull(p("الغي ستريك المشي"))
        assertTrue(FastParser.mentionsStreak("عاوز تضيف لى ستريكات"))
        assertTrue(!FastParser.mentionsStreak("السير يوميا لمدة ساعة"))
    }

    @Test fun questions() {
        assertEquals(AskTime, p("الساعة كام؟"))
        assertEquals(AskTime, p("الساعه كم"))
        assertEquals(AskDate, p("النهارده إيه؟"))
    }

    @Test fun remember() {
        assertEquals(Remember("عيد ميلاد أمي يوم 5 مارس"), p("افتكر إن عيد ميلاد أمي يوم 5 مارس"))
    }

    @Test fun phraseKeys() {
        assertEquals(FastParser.phraseKey("وضع النوم"), FastParser.phraseKey("وضع النوم لو سمحت"))
        assertEquals(FastParser.phraseKey("شغّللي الفيس"), FastParser.phraseKey("شغللي الفيس!"))
        assertEquals(listOf("7"), FastParser.numbers("صحيني ٧"))
    }

    @Test fun goesToCloud() {
        assertNull(p("اكتبلي ايميل لمديري"))
        assertNull(p("صحيني 7 وافتح يوتيوب"))
        assertNull(p("صحيني"))
        assertNull(p("ايه احسن مطعم في المعادي"))
    }

    @Test fun aboutMe() {
        assertEquals(LocalIntent.AboutMe, FastParser.parse("تعرف ايه عني"))
        assertEquals(LocalIntent.AboutMe, FastParser.parse("انت عارف عني ايه؟"))
        assertEquals(LocalIntent.AboutMe, FastParser.parse("إيه اللي تعرفه عني"))
        assertEquals(LocalIntent.AboutMe, FastParser.parse("what do you know about me"))
        assertTrue(FastParser.parse("افتكر إن عيد ميلادي 5 مايو") is LocalIntent.Remember)
    }

    @Test fun openCode() {
        assertEquals(LocalIntent.OpenCodeTask("يعمل script بايثون يطبع التاريخ"), FastParser.parse("خلّي OpenCode يعمل script بايثون يطبع التاريخ"))
        assertEquals(LocalIntent.OpenCodeTask("قولي إصدار بايثون"), FastParser.parse("opencode: قولي إصدار بايثون"))
        assertEquals(LocalIntent.OpenCodeTask("اعمل موقع بسيط"), FastParser.parse("اطلب من opencode اعمل موقع بسيط"))
        assertEquals(LocalIntent.OpenCodeTask("يعرف اصدار بايثون"), FastParser.parse("خلى opencode يعرف اصدار بايثون"))
        assertNull(FastParser.parse("opencode بطيء ليه؟"))
        assertEquals(LocalIntent.OpenCodeGo, FastParser.parse("نفّذ"))
        assertEquals(LocalIntent.OpenCodeGo, FastParser.parse("كمل ونفذ"))
    }

    // ---------- the whole request must be understood ----------

    private fun cloud(vararg phrases: String) = phrases.forEach { assertNull(it, p(it)) }

    @Test fun alarmWithMoreToItGoesToCloud() {
        cloud(
            "الغي منبه الساعة 7", "امسح منبه 7", "مش عايز منبه 7", "وقف منبه الساعة 6",
            "نبهني الساعة 5 أكلم أحمد", "صحيني يوم الجمعة الساعة 6 الصبح", "صحيني كل يوم 7", "صحيني بعد بكرة الساعة 7",
            "صحيني 7 أو 8", "نبهني قبل المغرب بنص ساعة", "نبهني بعد 10 دقايق أطفي الفرن", "نبهني بعد الساعة 7", "صحيني 7 الصبح بالليل",
        )
    }

    @Test fun clockTimesEgyptiansSay() {
        assertEquals(Alarm(6, 55), p("صحيني ٧ إلا خمسة الصبح"))
        assertEquals(Alarm(6, 50), p("صحيني 7 الا 10 دقايق"))
        assertEquals(Alarm(7, 25), p("منبه 7 ونص الا خمسة"))
        assertEquals(Alarm(7, 35), p("منبه 7 ونص وخمسة"))
        assertEquals(Alarm(7, 5), p("صحيني الساعة سبعة وخمسة"))
        assertEquals(Alarm(12, 45), p("منبه 1 الا ربع الضهر"))
        assertEquals(Alarm(23, 45), p("منبه 12 الا ربع بالليل"))
        assertEquals(Alarm(0, 0), p("منبه 12 بالليل"))
        assertEquals(Alarm(2, 0), p("صحيني 2 بالليل"))
        assertEquals(Alarm(12, 0), p("منبه الساعة الثانية عشر الضهر"))
        assertNull(p("منبه 25"))
        assertNull(p("منبه 7:75"))
    }

    @Test fun durationsEgyptiansSay() {
        assertEquals(Timer(1200), p("نبهني بعد تلت ساعة"))
        assertEquals(Timer(1200), p("تايمر تلت ساعة"))
        assertEquals(Timer(9000), p("تايمر ساعتين ونص"))
        assertEquals(Timer(12600), p("تايمر 3 ساعات ونص"))
        assertEquals(Timer(2700), p("مؤقت ساعة إلا ربع"))
        assertEquals(Timer(4200), p("تايمر ساعة وعشر دقايق"))
        assertEquals(Timer(4200), p("تايمر ساعة و10"))
        assertEquals(Timer(5100), p("تايمر ساعة وخمسة وعشرين دقيقة"))
        assertEquals(Timer(600), p("صحيني كمان 10 دقايق"))
        assertEquals(LocalIntent.Habit("study", 150.0, "minutes"), p("ذاكرت ساعتين ونص"))
        assertEquals(LocalIntent.Habit("study", 150.0, "minutes"), p("ذاكرت فيزيا ساعتين ونص"))
        assertEquals(LocalIntent.Habit("sleep", 6.5, "hours"), p("نمت 6 ساعات ونص"))
        assertEquals(LocalIntent.Habit("exercise", 20.0, "minutes"), p("اتمرنت تلت ساعة"))
    }

    @Test fun decimalAmounts() {
        assertEquals(LocalIntent.Habit("study", 90.0, "minutes"), p("ذاكرت 1.5 ساعة"))
        assertEquals(LocalIntent.Habit("study", 90.0, "minutes"), p("ذاكرت ١٫٥ ساعة"))
        assertEquals(LocalIntent.Habit("sleep", 6.5, "hours"), p("نمت 6.5 ساعة"))
        assertEquals(LocalIntent.Habit("sleep", 7.25, "hours"), p("نمت 7,25 ساعات"))
        assertEquals(LocalIntent.Habit("exercise", 2.5, "minutes"), p("جريت 2.5 دقيقة"))
        assertEquals(Timer(5400), p("تايمر 1.5 ساعة"))
        // an amount that can't be read is never logged as one whole unit
        cloud("ذاكرت 1/2 ساعة", "نمت 6-7 ساعة", "ذاكرت 1.5.2 ساعة", "تايمر 1/2 ساعة")
        // no amount at all still means one
        assertEquals(LocalIntent.Habit("study", 60.0, "minutes"), p("ذاكرت فيزيا ساعة"))
    }

    @Test fun lookalikesGoToCloud() {
        cloud(
            "عداد النور قرا 450", "وقف التايمر", "الغي تايمر 10",
            "ماتش الأهلي الساعة كام؟", "الساعة كام في نيويورك", "مواعيدي النهارده ايه", "الجو النهارده ايه", "what time is it in London",
            "سجل خروج من الفيسبوك", "احفظ الصورة دي", "ذاكرت كام ساعة النهارده؟", "شربت كام كوباية مية؟",
            "افتح WhatsApp وابعت لأحمد إني جاي", "افتح يوتيوب على أغنية عمرو دياب", "افتح الكاميرا وصورني",
        )
    }

    @Test fun factsKeepTheirWords() {
        assertEquals(Remember("إني بحب القهوة سادة"), p("افتكر إني بحب القهوة سادة"))
        assertEquals(Remember("رقم العربية 1234"), p("سجّل إن رقم العربية 1234"))
        assertEquals(Remember("بحب القهوة"), p("احفظ إنّ بحب القهوة"))
        assertEquals(Remember("انتيمي اسمه علي"), p("افتكر انتيمي اسمه علي"))
    }

    /** Everyday commands that must stay instant, however politely they're said. */
    @Test fun everydayCommandsStayLocal() {
        for (s in listOf(
            "صحيني الساعة 7", "صحيني 7 الصبح لو سمحت", "اعمل منبه الساعة 6 ونص الصبح", "اعملي منبه 8", "حطلي منبه ل7 الصبح", "منبه 7ونص",
            "عايز منبه على 9 بالليل", "صحيني بكرة 7", "ممكن منبه 5 العصر", "نبهني الساعة 10 من فضلك", "set an alarm for 7am", "منبه 7.30",
        )) assertTrue(s, p(s) is Alarm)
        for (s in listOf(
            "تايمر 10", "اعمل تايمر 5 دقايق", "تايمر لمدة ربع ساعة", "حطلي مؤقت على 20 دقيقة", "نبهني بعد ساعة", "نبهني بعد ساعة من دلوقتي",
            "عداد 3 دقايق", "timer 5 min", "عشر دقايق",
        )) assertTrue(s, p(s) is Timer)
        for (s in listOf("الساعة كام دلوقتي؟", "هي الساعة كام", "طب الساعة كام", "الوقت كام يا نوفا", "what time is it")) assertEquals(s, AskTime, p(s))
        for (s in listOf("النهارده كام", "تاريخ النهارده ايه", "احنا في يوم ايه", "what day is it today")) assertEquals(s, AskDate, p(s))
        assertEquals(OpenApp(listOf("YouTube", "يوتيوب")), p("افتح يوتيوب لو سمحت"))
        assertEquals(OpenApp(listOf("علي اكسبريس")), p("افتح علي اكسبريس"))
        assertEquals(OpenApp(listOf("بنك مصر")), p("افتح تطبيق بنك مصر"))
    }

    // ---------- WhatsApp ----------

    @Test fun mediaIsNotATextMessage() {
        assertNull(MessageIntent.parse("ابعت لأحمد الصورة على الواتس وقوله دي الفاتورة"))
        assertNull(MessageIntent.parse("ابعت على الواتس لأحمد الصورة وقوله دي الفاتورة"))
        assertEquals("أحمد", MessageIntent.parse("كلم أحمد على الواتس وقوله إني هتأخر نص ساعة")?.to)
        assertEquals("وصلت الحمد لله", MessageIntent.parse("ابعت لماما على الواتساب: وصلت الحمد لله")?.literal)
    }
}
