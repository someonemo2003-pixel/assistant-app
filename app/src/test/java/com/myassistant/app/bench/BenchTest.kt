package com.myassistant.app.bench

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File

/**
 * Nova's benchmark: Egyptian Arabic requests through the real agent, fast brain, tool choice, router and memory. Only the
 * model's words and what the tools do are made up, so it needs no internet, key or phone. It says nothing about how good a
 * real model's answers are, or how fast a phone is. Each case is a test of its own: one that stops passing fails the build.
 */
@RunWith(Parameterized::class)
class BenchTest(private val case: Case) {
    @Test fun passes() = runBlocking {
        val (ok, got) = withTimeout(25_000) { case.run() }
        if (ok) passed += case.area
        assertTrue("${case.id} [${case.sev}] «${case.text}»\nمطلوب: ${case.want}\nحصل: $got", ok)
    }

    companion object {
        private val passed = mutableListOf<String>()

        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun all(): List<Case> {
            cases.clear()
            defineCases(File("../modules"))
            defineExtra()
            defineFixes()
            defineStreaks()
            return cases.toList()
        }

        @JvmStatic @AfterClass fun summary() {
            cases.groupBy { it.area }.forEach { (area, list) -> println("$area: ${passed.count { it == area }}/${list.size}") }
            println("NOVA BENCHMARK ${passed.size}/${cases.size}")
            metrics.forEach { (k, v) -> println("$k = $v") }
        }
    }
}

class BenchToolsTest {
    /** The benchmark builds its own tool list (AppGraph needs a phone): it must stay the same as the app's. */
    @Test fun sameToolsAsTheApp() {
        val app = File("src/main/java/com/myassistant/app/AssistantApp.kt").readText().replace("\r\n", "\n")
            .substringAfter("private val actionTools = listOf(").substringBefore("\n    )\n")
        val inApp = Regex("(\\w+Tool)\\(\\)").findAll(app).map { it.groupValues[1] }.toList()
        assertEquals(inApp, realActionTools().map { it.javaClass.simpleName })
    }
}
