package com.myassistant.app.tasks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TaskMathTest {
    private val today = LocalDate.parse("2026-12-24").toEpochDay()

    @Test fun readsDays() {
        assertEquals(today, TaskMath.day("النهاردة", today))
        assertEquals(today + 1, TaskMath.day("بكرة", today))
        assertEquals(today + 2, TaskMath.day("بعد بكره", today))
        assertEquals(today + 1, TaskMath.day("Tomorrow", today))
        assertEquals(today + 8, TaskMath.day("2027-01-01", today))
        // Google sends a full time
        assertEquals(today, TaskMath.day("2026-12-24T00:00:00.000Z", today))
        assertNull(TaskMath.day("2026-02-31", today))
        assertNull(TaskMath.day("قريب", today))
    }

    @Test fun ordersByDateThenPriorityThenAge() {
        val tasks = listOf(
            Task(1, "a"), Task(2, "b", due = today), Task(3, "c", due = today, priority = Priority.HIGH), Task(4, "d", due = today - 1),
            Task(5, "e", priority = Priority.LOW), Task(6, "f", done = true, doneAt = 1), Task(7, "g", done = true, doneAt = 2),
        )
        assertEquals(listOf(4L, 3, 2, 5, 1, 7, 6), TaskMath.sorted(tasks).map { it.id })
    }

    @Test fun overdueOnlyWhenOpenAndPast() {
        assertTrue(TaskMath.overdue(today - 1, false, today))
        assertFalse(TaskMath.overdue(today, false, today))
        assertFalse(TaskMath.overdue(today - 1, true, today))
        assertFalse(TaskMath.overdue(null, false, today))
    }

    @Test fun saysTheDay() {
        assertEquals("امبارح", TaskMath.dueText(today - 1, today))
        assertEquals("النهارده", TaskMath.dueText(today, today))
        assertEquals("28/12", TaskMath.dueText(today + 4, today))
        assertEquals("1/1/2027", TaskMath.dueText(today + 8, today))
    }

    @Test fun findsTheTaskMeant() {
        val tasks = listOf(Task(1, "أجيب عيش"), Task(12, "أجيب عيش وجبنة"), Task(3, "أكلم الدكتور"))
        assertEquals(listOf(1L), TaskMath.match(tasks, "اجيب  عيش").map { it.id })
        assertEquals(listOf(1L, 12), TaskMath.match(tasks, "عيش").map { it.id })
        assertEquals(listOf(12L), TaskMath.match(tasks, "#12").map { it.id })
        assertTrue(TaskMath.match(tasks, " ").isEmpty())
        assertTrue(TaskMath.match(tasks, "#99").isEmpty())
    }

    @Test fun knowsTalkOfTasks() {
        for (s in listOf("ضيف مهمة أجيب عيش", "إيه المهام اللي عليا", "add a task", "امسح التاسك دي", "مهامي النهارده")) assertTrue(s, TaskMath.mentions(s))
        for (s in listOf("الموضوع مهم", "ابعت لأحمد", "multitasking")) assertFalse(s, TaskMath.mentions(s))
    }

    @Test fun contextStaysShort() {
        assertNull(TaskMath.contextLine(listOf(Task(1, "x", done = true)), today))
        assertEquals("1 open", TaskMath.contextLine(listOf(Task(1, "x", due = today + 1)), today))
        val many = List(300) { Task(it + 1L, "م".repeat(200), due = today) }
        assertTrue(TaskMath.contextLine(many, today)!!.length < 400)
    }

    @Test fun priorities() {
        assertEquals(Priority.HIGH, Priority.of("عالية"))
        assertEquals(Priority.MEDIUM, Priority.of(" Medium "))
        assertNull(Priority.of("urgent"))
    }
}
