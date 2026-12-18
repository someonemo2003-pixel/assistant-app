package com.myassistant.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyQuoteTest {
    @Test fun roundTrip() {
        val q = ReplyQuote.Quote(fromNova = true, text = "  امتحان الخرسانة يوم ٣ يناير  ", at = 1_797_000_000_000L)
        val back = ReplyQuote.parse(ReplyQuote.json(q))!!
        assertTrue(back.fromNova)
        assertEquals("امتحان الخرسانة يوم ٣ يناير", back.text)
        assertEquals(q.at, back.at)
    }

    @Test fun badOrEmptyIsNull() {
        assertNull(ReplyQuote.parse(null))
        assertNull(ReplyQuote.parse("not json"))
        assertNull(ReplyQuote.parse("{\"nova\":true,\"text\":\"  \"}"))
    }

    @Test fun longQuoteIsCut() {
        val long = "ا".repeat(5000)
        assertEquals(ReplyQuote.MAX_CHARS, ReplyQuote.parse(ReplyQuote.json(ReplyQuote.Quote(false, long, 0)))!!.text.length)
        val model = ReplyQuote.forModel("ايوه", ReplyQuote.Quote(false, long, 0))
        assertTrue(model.length < ReplyQuote.MAX_CHARS + 200)
        assertTrue(model.endsWith("\n\nايوه"))
    }

    @Test fun modelTextNamesWhoAndKeepsTyped() {
        val m = ReplyQuote.forModel("فكرني بيها", ReplyQuote.Quote(true, "عندك ميعاد بكرة", 0))
        assertTrue(m.startsWith("[The user is replying to your (Nova's) earlier message:"))
        assertTrue(m.contains("«عندك ميعاد بكرة»"))
        assertTrue(m.endsWith("فكرني بيها"))
        assertTrue(ReplyQuote.forModel("x", ReplyQuote.Quote(false, "y", 0)).contains("the user's own earlier message"))
    }

    @Test fun snippetIsOneShortLine() {
        assertEquals("سطر واحد بس", ReplyQuote.snippet("سطر\n  واحد   بس"))
        val s = ReplyQuote.snippet("ب".repeat(300), 50)
        assertEquals(50, s.length)
        assertTrue(s.endsWith("…"))
    }
}
