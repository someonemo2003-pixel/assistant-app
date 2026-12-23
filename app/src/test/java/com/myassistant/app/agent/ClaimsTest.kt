package com.myassistant.app.agent

import com.myassistant.app.agent.Claims.Kind
import com.myassistant.app.tools.Outcome
import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClaimsTest {
    private fun tool(n: String, send: Boolean = false) = object : Tool {
        override val name = n
        override val title = n
        override val description = n
        override val parameters = Schema.obj()
        override val isSend = send
        override suspend fun execute(args: JSONObject, ctx: ToolContext) = ""
    }
    private val whatsapp = tool("send_whatsapp", send = true)
    private fun check(request: String, reply: String, vararg done: Pair<Tool, Outcome>, before: String = "") =
        Claims.unproven(request, before, reply, done.toList())

    @Test fun aSendNobodyMadeIsCaught() {
        for ((request, reply) in listOf(
            "قول لسارة إن الاجتماع اتأجل" to "بعت الرسالة لسارة.", "قوله إني وصلت" to "تمام، بعتهاله.", "وابعت لأحمد الملخص" to "الرسالة اتبعتت لأحمد",
            "ممكن تبعت لأحمد إني جاي؟" to "بعتّها لأحمد، تحب حاجة تانية؟", "رد على منى" to "خلاص رديت عليها", "ابعت لأحمد" to "تم إرسال الرسالة",
            "tell Sara I'm late" to "Done, I sent it to Sara.", "ابعتهاله" to "زي ما طلبت بعتها",
        )) assertEquals("$request / $reply", Kind.SENT, check(request, reply))
        assertEquals(Kind.BLOCKED, check("امنع تيك توك", "منعت تيك توك."))
        assertEquals(Kind.DELETED, check("الغي تذكير الدكتور", "لغيت التذكير."))
    }

    @Test fun aFailedOrUnsureOrUnrelatedStepIsNoProof() {
        for (step in listOf(whatsapp to Outcome.FAILED, whatsapp to Outcome.OPEN, tool("open_app") to Outcome.DONE, tool("read_screen") to Outcome.DONE,
            tool("find_contact") to Outcome.DONE, tool("draft_email") to Outcome.DONE, tool("read_message") to Outcome.DONE))
            assertEquals(step.first.name, Kind.SENT, check("ابعت لأحمد", "بعتها لأحمد", step))
        assertEquals(Kind.DELETED, check("امسح التذكير", "مسحته", tool("list_reminders") to Outcome.DONE))
    }

    @Test fun aRealStepProvesIt() {
        assertNull(check("ابعت لأحمد", "بعتها لأحمد", whatsapp to Outcome.FAILED, tool("do_steps") to Outcome.DONE))
        assertNull(check("ابعت لأحمد", "بعتها لأحمد", whatsapp to Outcome.DONE))
        assertNull(check("امنع تيك توك", "منعته", tool("block_app") to Outcome.DONE))
        assertNull(check("امسح التذكير", "مسحته", tool("cancel_reminder") to Outcome.DONE))
    }

    @Test fun ordinaryAnswersAreLeftAlone() {
        for ((request, reply) in listOf(
            "لخصلي الإيميلات" to "بعت لك الملخص هنا", "ابعتلي الملخص هنا" to "بعتلك الملخص", "ابعت لأحمد" to "مقدرتش أتأكد إنها اتبعتت",
            "ابعت لأحمد" to "أحمد بعت رسالة قبلها", "ابعت لأحمد" to "أبعتله إيه؟", "ابعت لأحمد" to "الرسالة: «بعت الفلوس». أبعتها؟",
            "ابعتلي الملف" to "تم إرسال الملف", "ابعت لي الملخص" to "الملخص اتبعت", "send me the file" to "I sent the file",
            "شيل الجملة الأخيرة من النص ده" to "شلتها: صباح الخير", "remove the last word" to "Removed: hello", "انت بعت الرسالة لأحمد؟" to "أيوه بعتها من ساعة", "قولي نكتة" to "بعت النكتة", "صباح الخير" to "بعت الرسالة",
            "ابعت لأحمد" to "تمام، مابعتش.", "tell Sara" to "I couldn't confirm it was sent", "امسح التذكير" to "مفيش تذكير اتمسح",
        )) assertNull("$request / $reply", check(request, reply))
    }

    @Test fun aPlainYesIsCheckedUnlessItWasAlreadyDone() {
        assertEquals(Kind.SENT, check("اه", "بعتها لأحمد", before = "أبعتها لأحمد؟"))
        assertNull(check("تمام", "أيوه بعتها لأحمد", before = "بعتّ لـ أحمد: «جاي»"))
    }

    @Test fun theHonestAnswersAreNotClaims() {
        for (kind in Kind.entries) assertEquals(kind.name, false, Claims.says(kind, kind.not))
        assertEquals(false, Claims.says(Kind.SENT, Claims.PRESSED))
        assertEquals(false, Claims.says(Kind.SENT, "معرفش بعتها ولا لأ"))
    }

    @Test fun aLongAnswerKeepsItsOtherContent() {
        assertEquals("الحقيقة", Claims.corrected("بعتها لأحمد.", "الحقيقة"))
        val long = "بعتها لأحمد. " + "ملخص الاجتماع ".repeat(20)
        assertEquals(long.trimEnd() + "\n\nالحقيقة", Claims.corrected(long, "الحقيقة"))
    }

    @Test fun theSameMessageHasOneKey() {
        val a = Claims.sendKey("""{"to":"أحمد","message":"مبروك"}""")
        assertEquals(a, Claims.sendKey("""{ "message": "مبروك ", "to": "احمد", "app": "WhatsApp" }"""))
        assertNotEquals(a, Claims.sendKey("""{"to":"أحمد","message":"مبروك يا صاحبي"}"""))
        assertNotEquals(a, Claims.sendKey("""{"to":"محمد","message":"مبروك"}"""))
        // Two different messages, though neither has a word in it.
        assertNotEquals(Claims.sendKey("""{"to":"أحمد","message":"👍"}"""), Claims.sendKey("""{"to":"أحمد","message":"❤️"}"""))
        assertNotEquals(Claims.sendKey("""{"to":"أحمد","message":"جاي؟"}"""), Claims.sendKey("""{"to":"أحمد","message":"جاي!"}"""))
        assertNull(Claims.sendKey("not json"))
        assertEquals(Outcome.DONE, Outcome.of(Claims.ALREADY_SENT))
    }
}
