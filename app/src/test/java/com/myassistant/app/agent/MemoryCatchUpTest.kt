package com.myassistant.app.agent

import com.myassistant.app.core.ChatMessage
import com.myassistant.app.core.Role
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryCatchUpTest {
    private var readTo = 0L
    private val chat = (1L..6L).map { ChatMessage(role = Role.USER, text = "رسالة $it", createdAt = it) }
    private val calls = mutableListOf<Int>()

    private fun catchUp(fail: Boolean = false) = MemoryCatchUp(
        since = { _, after -> chat.filter { it.createdAt > after } },
        readTo = ::readTo,
        extract = { calls += it.size; delay(20); if (fail) error("no net"); 2 },
    )

    @Test fun twoAnswersCloseTogetherReadTheMessagesOnce() = runBlocking {
        val c = catchUp()
        val a = async { c.run(1) }
        val b = async { yield(); c.run(1) }
        assertEquals(2, a.await() + b.await())
        assertEquals(listOf(6), calls)
        assertEquals(6L, readTo)
    }

    @Test fun aFailedReadIsTriedAgainNextTime() = runBlocking {
        runCatching { catchUp(fail = true).run(1) }
        assertEquals(0L, readTo)
        assertEquals(2, catchUp().run(1))
    }

    @Test fun aFewMessagesWait() = runBlocking {
        readTo = 1L
        assertEquals(0, catchUp().run(1))
        assertEquals(emptyList<Int>(), calls)
    }
}
