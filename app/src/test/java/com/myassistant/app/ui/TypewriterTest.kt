package com.myassistant.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TypewriterTest {
    @Test fun oneWordAtATime() {
        val t = "أهلا يا محمد عامل ايه"
        val a = Typewriter.next(t, 0)
        assertEquals("أهلا", t.substring(0, a))
        val b = Typewriter.next(t, a)
        assertEquals("أهلا يا", t.substring(0, b))
    }

    @Test fun catchesUpOnLongText() {
        val t = (1..400).joinToString(" ") { "كلمة" }
        var shown = 0
        var steps = 0
        while (shown < t.length) { shown = Typewriter.next(t, shown); steps++ }
        assertEquals(t.length, shown)
        // 400 words in well under 400 steps (~4.5 s at 30 ms a step).
        assertTrue("took $steps steps", steps < 150)
    }

    @Test fun doneStaysDone() {
        assertEquals(3, Typewriter.next("abc", 3))
        assertEquals(0, Typewriter.next("", 0))
    }

    @Test fun keepsTheSamePart() {
        assertEquals(6, Typewriter.keep("hello world", "hello there"))
        assertEquals(0, Typewriter.keep("abc", ""))
        assertEquals(3, Typewriter.keep("abc", "abcdef"))
    }

    @Test fun hidesThinking() {
        assertEquals("", Typewriter.visible("<think>let me see"))
        assertEquals("الجواب", Typewriter.visible("<think>hmm</think>\nالجواب"))
        assertEquals("عادي", Typewriter.visible("عادي"))
    }
}
