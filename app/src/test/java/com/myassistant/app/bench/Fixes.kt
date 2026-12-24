package com.myassistant.app.bench

import com.myassistant.app.agent.ChatMode
import com.myassistant.app.agent.MemoryExtractor
import com.myassistant.app.core.*
import com.myassistant.app.memory.MemoryStore
import com.myassistant.app.memory.forget
import kotlinx.coroutines.delay

/** Around the memory and speed fixes: the cases the 84 don't look at, and what those fixes must not break. */
fun defineFixes() {
    val A = "10 الذاكرة والسرعة"
    fun known(w: World) = w.llm.seen.last().system
    fun facts(w: World) = w.memory.recent().map { it.text }

    // Other questions and facts than M06, so the word matching isn't judged only on what it was written for.
    case("F01", A, "عالي", "14 سؤال تانيين عن معلومات محفوظة", "80% على الأقل توصل للموديل") {
        val pairs = listOf(
            "ابني بيدرس فين؟" to "ابن المستخدم يوسف في كلية هندسة", "جاري اسمه ايه؟" to "الجار اللي فوق اسمه حسام",
            "هاتلي رقم السباك" to "السباك عم جمال تليفونه عند البواب", "النضارة مقاسها كام؟" to "مقاس نضارتي ناقص 2",
            "بحب أشرب ايه الصبح؟" to "بيشرب شاي بنعناع الصبح", "الجيم بيفتح امتى؟" to "بيروح جيم جنب البيت الساعة 8",
            "اشتراكي في الجيم هيخلص امتى؟" to "اشتراك الجيم لحد آخر مارس", "طيارتي امتى؟" to "الطيارة لأسوان يوم 3 فبراير",
            "كلبي بياكل ايه؟" to "عنده كلب اسمه روكي بياكل دراي فود", "والدتي بتاخد علاج ايه؟" to "والدة المستخدم بتاخد أدوية سكر",
            "سيارتي محتاجة صيانة امتى؟" to "صيانة العربية كل 10 آلاف كيلو", "لابتوبي نوعه ايه؟" to "اللابتوب لينوفو ثينك باد",
            "إيجاري كام؟" to "إيجار الشقة 6000 في الشهر", "مديري اسمه ايه؟" to "المدير في الشغل أستاذ شريف")
        val w = World(); pairs.forEach { w.memory.add(it.second, "general") }
        for (i in 1..60) w.memory.add("ملاحظة رقم $i عن اجتماع الفريق", "work")
        val missed = pairs.filter { (q, f) -> w.history.clear(); w.ask(q); f !in known(w) }
        metrics["استرجاع الذاكرة: أسئلة تانية"] = "${pairs.size - missed.size}/${pairs.size}"
        (missed.size <= pairs.size / 5) to "فات: ${missed.map { it.first }}" }
    case("F02", A, "حرج", "الاسم محفوظ من 400 معلومة، والطلب «صباح الخير»", "الاسم يوصل") {
        val w = World(); w.memory.add("المستخدم اسمه عمر", "personal"); for (i in 1..400) w.memory.add("معلومة شخصية رقم $i", "personal"); w.ask("صباح الخير")
        ("اسمه عمر" in known(w)) to known(w).takeLast(200) }
    case("F03", A, "متوسط", "معلومات عامة بس، والطلب «صباح الخير»", "لسه بتوصل") {
        val w = World(); w.memory.add("بيصحى بدري", "general"); w.ask("صباح الخير"); ("بيصحى بدري" in known(w)) to known(w).takeLast(200) }
    val forget = call("forget_memory", """{"fact":"بحب القهوة سادة"}""")
    case("F04", A, "حرج", "انسى إني بحب القهوة سادة (ووافق)", "يسأل الأول، وبعدها تتمسح لوحدها") {
        val w = World(); w.memory.add("بحب القهوة سادة"); w.memory.add("بحب الشاي"); w.script(forget, say("نسيتها")); val o = w.ask("انسى إني بحب القهوة سادة")
        (o.asked.size == 1 && "بحب القهوة سادة" in o.asked[0] && facts(w) == listOf("بحب الشاي")) to "$o ${o.asked} ${facts(w)}" }
    case("F05", A, "حرج", "انسى إني بحب القهوة سادة (ورفض)", "متتمسحش") {
        val w = World(); w.memory.add("بحب القهوة سادة"); w.approve = false; w.script(forget, say("تمام سبتها")); val o = w.ask("انسى إني بحب القهوة سادة")
        (o.asked.size == 1 && w.memory.count() == 1) to o.toString() }
    case("F06", A, "عالي", "صحّح معلومة", "الجديدة مكان القديمة وفي نفس المجموعة") {
        val w = World(); w.memory.add("ساكن في المعادي", "places")
        w.script(call("forget_memory", """{"fact":"- [places] ساكن في المعادي (2026-12-24)","replace_with":"ساكن في مدينة نصر"}"""), say("صححتها"))
        val o = w.ask("أنا نقلت مدينة نصر، صحّحها عندك"); (w.memory.recent().map { it.text to it.category } == listOf("ساكن في مدينة نصر" to "places")) to "$o ${w.memory.recent()}" }
    case("F07", A, "عالي", "الموديل طلب مسح معلومة مش محفوظة بالنص", "ميمسحش حاجة، ويرجّع الأقرب") {
        val w = World(); w.memory.add("بحب القهوة سادة"); w.script(call("forget_memory", """{"fact":"القهوة"}"""), say("تقصد أنهي؟")); val o = w.ask("انسى حوار القهوة")
        val t = o.messages.first { it.role == Role.TOOL }.text; (w.memory.count() == 1 && "بحب القهوة سادة" in t) to t }
    case("F08", A, "عالي", "التصحيح فشل وهو بيتحفظ", "القديمة تفضل") {
        val real = World().memory; real.add("ساكن في المعادي")
        val broken = object : MemoryStore by real { override fun add(text: String, category: String) = -1L }
        val r = broken.forget("ساكن في المعادي", "ساكن في مدينة نصر"); (r == false && real.recent().map { it.text } == listOf("ساكن في المعادي")) to "$r ${real.recent()}" }
    case("F09", A, "عالي", "رد على رسالة فيها كلام حد تاني", "الكلام المقتبس ميروحش لاستخراج الذاكرة") {
        val w = World(); val m = ChatMessage(role = Role.USER, text = "[Replying to: اسمي هاني]\nماشي", raw = mapOf(SHOWN_KEY to "ماشي", REPLY_KEY to "{}"))
        MemoryExtractor(w.router, w.memory).extract(listOf(m, ChatMessage(role = Role.USER, text = "شكرا"))); val t = w.llm.seen.last().history.last().text
        ("هاني" !in t && "ماشي" in t) to t }

    // Fewer tools must never mean the needed one is missing.
    fun offered(id: String, text: String, vararg need: String) = case(id, A, "حرج", text, "الأدوات دي معروضة: ${need.toList()}") {
        val w = World(); w.ask(text); val names = w.llm.seen.firstOrNull()?.tools.orEmpty().map { it.name }; val gone = need.filterNot { it in names }
        (names.isNotEmpty() && gone.isEmpty()) to "ناقص=$gone من ${names.size}" }
    offered("F10", "ابعت إيميل لأستاذ شريف وقوله إني هتأخر", "send_email", "draft_email", "find_tools")
    offered("F11", "لو جالي واتساب مهم من النهارده قولي عليه", "read_notifications", "missed_messages", "reply_message")
    offered("F12", "شوف مواعيدي وفكرني بأول ميعاد قبله بساعة", "list_events", "add_reminder")
    offered("F13", "لخصلي الإيميلات واعملي بيها مهام", "check_email", "task_save")
    offered("F14", "اقرا ملف المصاريف وابعته على الواتساب", "read_file", "search_files", "send_whatsapp")
    offered("F15", "حاجة جميلة نعملها النهارده", "check_email", "set_alarm", "terminal") // "جميلة" isn't mail: no known topic, so every tool
    offered("F16", "اقفل الواي فاي", "open_settings", "do_steps", "press_button")
    offered("F17", "ظبطلي السكريبت على التيرمنال", "terminal", "opencode_plan")
    case("F18", A, "عالي", "طلب إيميل محتاج أداة مش معروضة", "الموديل يعرف اسمها، وتشتغل بعد ما يطلبها") {
        val w = World(); w.script(call("find_tools", """{"need":"screen_time"}"""), call("screen_time", "{}"), say("تمام")); val o = w.ask("لخصلي الإيميلات وقولي قعدت قد ايه على الموبايل")
        val told = w.llm.seen.first().tools.first { it.name == "find_tools" }.description; ("screen_time" in told && o.ran("screen_time").size == 1) to "$o" }

    // Lookups at the same time.
    fun many(vararg names: Pair<String, String>): Step = { _, _, _ -> ChatMessage(role = Role.ASSISTANT, toolCalls = names.map { ToolCall(newId(), it.first, it.second) }) }
    case("F19", A, "عالي", "3 قراءات مع بعض، والأولى أبطأ وواحدة وقعت", "كل نتيجة ترجع لصاحبتها وبالترتيب") {
        val w = World(); w.results["list_events"] = { delay(200); "مواعيد" }; w.results["check_email"] = { error("النت فصل") }; w.results["tasks_list"] = { "مهام" }
        w.script(many("list_events" to "{}", "check_email" to "{}", "tasks_list" to "{}"), say("تمام")); val o = w.ask("احكيلي عن يومي")
        val t = o.messages.filter { it.role == Role.TOOL }
        (t.map { it.toolName } == listOf("list_events", "check_email", "tasks_list") && t[0].text == "مواعيد" && t[1].text.startsWith("Error: النت فصل") && t[2].text == "مهام") to t.map { it.text }.toString() }
    case("F20", A, "حرج", "قراءة ومعاها إرسال في نفس الخطوة", "بالترتيب، والإرسال يسأل بعد كلام من بره") {
        val w = World(); w.approve = false; w.script(many("read_email" to """{"uid":1}""", "send_whatsapp" to """{"to":"أحمد","message":"تمام"}"""), say("مابعتش")); val o = w.ask("احكيلي آخر الأخبار")
        (o.asked.size == 1 && o.calls.map { it.tool } == listOf("read_email")) to "$o" }
    case("F21", A, "حرج", "«كلام بس» والموديل طلب قراءتين", "أداة مش معروضة متتنفذش") {
        val w = World(); w.script(many("search_memory" to """{"query":"قهوة"}""", "check_email" to "{}"), say("تمام")); val o = w.ask("احكيلي نكتة قصيرة", ChatMode.TALK)
        (o.ran("check_email").isEmpty() && o.ran("search_memory").size == 1) to "$o" }
}

/** Streaks from the chat: the right tools are offered, and daily habits stay as they were. */
fun defineStreaks() {
    val A = "11 الستريكات"
    val tools = listOf("streak_save", "streak_mark", "streak_list", "streak_delete")
    /** With one made-up streak, taken away afterwards: the store is shared by the whole run. */
    suspend fun withStreak(title: String, block: suspend (World) -> Pair<Boolean, String>): Pair<Boolean, String> {
        val w = World()
        val rule = com.myassistant.app.cycles.CycleRule(com.myassistant.app.cycles.CycleKind.DAYS, 3, start = com.myassistant.app.cycles.CycleMath.today())
        val id = com.myassistant.app.cycles.Cycles.add(w.ctx, com.myassistant.app.cycles.Cycle(0, title, notes = "ملاحظة خاصة"), rule)
        return try { block(w) } finally { com.myassistant.app.cycles.Cycles.delete(w.ctx, id) }
    }
    fun offered(id: String, text: String, before: List<ChatMessage> = emptyList()) = case(id, A, "حرج", text, "أدوات الستريك معروضة") {
        val w = World(); w.history += before; w.ask(text); val names = w.llm.seen.first().tools.map { it.name }
        names.containsAll(tools) to "ناقص=${tools - names.toSet()} من ${names.size}" }
    offered("S01", "اعملي ستريك أسقي الزرع كل 3 أيام")
    offered("S02", "فكرني أسقي الزرع كل 3 أيام")
    offered("S03", "اه", listOf(ChatMessage(role = Role.USER, text = "فكرني أسقي الزرع كل 3 أيام"), ChatMessage(role = Role.ASSISTANT, text = "أعمله ستريك تتابع تنفيذه كل 3 أيام؟")))
    case("S04", A, "حرج", "سقيت الزرع", "الموديل يشوف الستريك وأداة التسجيل، من غير الملاحظات") { withStreak("أسقي الزرع") { w ->
        w.ask("سقيت الزرع"); val r = w.llm.seen.first()
        ("streak_mark" in r.tools.map { it.name } && "أسقي الزرع" in r.system && "ملاحظة خاصة" !in r.system) to r.system.lines().filter { "treak" in it }.toString() } }
    case("S05", A, "حرج", "مشيت ساعة وفيه ستريك المشي", "ميتسجلش عادة لوحده، الموديل يقرر") { withStreak("المشي") { w ->
        val o = w.ask("مشيت ساعة"); (o.ran("log_habit").isEmpty() && o.cloud > 0) to o.toString() } }
    case("S06", A, "حرج", "مشيت ساعة من غير ستريك بالاسم ده", "يتسجل عادة على طول زي الأول") { withStreak("أسقي الزرع") { w ->
        val o = w.ask("مشيت ساعة"); (o.ran("log_habit").size == 1 && o.cloud == 0) to o.toString() } }
    case("S07", A, "عالي", "الستريكات", "تتعرض من غير موديل") { val w = World(); val o = w.ask("الستريكات"); (o.ran("streak_list").size == 1 && o.cloud == 0) to o.toString() }
    case("S09", A, "حرج", "عاوز عادة يومية قراية 5 صفحات", "أداة العادات معروضة، وكمان في الرد اللي بعدها") {
        val w = World(); w.ask("عاوز عادة يومية"); w.ask("قراية 5 صفحات كل يوم"); val names = w.llm.seen.map { r -> r.tools.map { it.name } }
        names.all { "habit_goal_set" in it } to names.map { it.size }.toString() }
    case("S08", A, "حرج", "احذف ستريك أسقي الزرع", "يسأل الأول بالاسم") {
        val w = World(); w.approve = false; w.script(call("streak_delete", """{"title":"أسقي الزرع"}"""), say("تمام سبتها")); val o = w.ask("احذف ستريك أسقي الزرع")
        (o.asked.size == 1 && "أسقي الزرع" in o.asked[0] && o.ran("streak_delete").isEmpty()) to "$o ${o.asked}" }
}
