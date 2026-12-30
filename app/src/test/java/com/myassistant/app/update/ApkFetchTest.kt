package com.myassistant.app.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The update's download against a small server on this computer that cuts, refuses or hangs. */
class ApkFetchTest {
    private val whole = ByteArray(300_000) { (it % 251).toByte() }
    private val size = whole.size.toLong()
    private val part = File.createTempFile("update", ".part").apply { delete() }
    private val client = OkHttpClient.Builder().retryOnConnectionFailure(false).build()
    private val quick = listOf(1L, 1L, 1L, 1L)

    /** The Range each request asked for (null = from the start). */
    private val asked = CopyOnWriteArrayList<String?>()
    private var server: ServerSocket? = null

    @After fun close() { server?.close(); part.delete() }

    private fun serve(answer: (n: Int, from: Int, out: OutputStream) -> Unit): String {
        val s = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1")).also { server = it }
        thread(isDaemon = true) {
            while (!s.isClosed) runCatching {
                s.accept().use { c ->
                    val lines = generateSequence(c.getInputStream().bufferedReader()::readLine).takeWhile { it.isNotEmpty() }.toList()
                    val range = lines.firstOrNull { it.startsWith("Range:", true) }?.substringAfter(':')?.trim()
                    asked += range
                    answer(asked.size, range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0, c.getOutputStream())
                    c.getOutputStream().flush()
                }
            }
        }
        return "http://127.0.0.1:${s.localPort}/nova.apk"
    }

    private fun OutputStream.head(status: String, length: Int, vararg more: String) =
        write((listOf("HTTP/1.1 $status", "Content-Length: $length", "Connection: close") + more).joinToString("\r\n", postfix = "\r\n\r\n").toByteArray())

    /** The rest from [from], but only [send] bytes of it before the line is cut. */
    private fun OutputStream.rest(from: Int, send: Int = whole.size - from) {
        if (from == 0) head("200 OK", whole.size) else head("206 Partial Content", whole.size - from, "Content-Range: bytes $from-${whole.size - 1}/${whole.size}")
        write(whole, from, send)
    }

    private fun fetch(url: String, last: OkHttpClient = client) = runBlocking { ApkDownload.fetch(client, last, url, part, size, quick) }

    private fun failure(url: String): Throwable = runCatching { fetch(url) }.exceptionOrNull()!!

    @Test fun aCutDownloadCarriesOnByItself() {
        val url = serve { n, from, out -> out.rest(from, if (n < 3) 100_000 else whole.size - from) }
        fetch(url)
        assertArrayEquals(whole, part.readBytes())
        assertEquals(3, asked.size)
        assertNull(asked[0])
        assertTrue(asked[1]!!.startsWith("bytes=") && asked[1] != "bytes=0-")
    }

    @Test fun aServerWithoutResumeStartsOver() {
        part.writeBytes(whole.copyOf(1000))
        fetch(serve { _, _, out -> out.rest(0) })
        assertArrayEquals(whole, part.readBytes())
    }

    @Test fun bytesFromAnotherPlaceAreNotAdded() {
        part.writeBytes(whole.copyOf(1000))
        val url = serve { n, from, out -> out.rest(if (n == 1) 500 else from) }
        fetch(url)
        assertArrayEquals(whole, part.readBytes())
        assertEquals(listOf("bytes=1000-", null), asked.toList())
    }

    @Test fun anAnswerThatDoesNotSayWhereItStartsIsNotAdded() {
        part.writeBytes(whole.copyOf(1000))
        val url = serve { n, from, out ->
            if (n == 1) { out.head("206 Partial Content", whole.size - 1000); out.write(whole, 0, whole.size - 1000) } else out.rest(from)
        }
        fetch(url)
        assertArrayEquals(whole, part.readBytes())
        assertNull(asked[1])
    }

    @Test fun aServerWithABadCertificateIsNotTriedAgain() {
        val bad = javax.net.ssl.SSLHandshakeException("no trust").apply { initCause(java.security.cert.CertificateException("expired")) }
        assertFalse(ApkDownload.passing(bad))
        assertFalse(ApkDownload.passing(javax.net.ssl.SSLPeerUnverifiedException("other name")))
        assertTrue(ApkDownload.passing(javax.net.ssl.SSLHandshakeException("connection closed")))
    }

    @Test fun aPartTheServerRefusesIsDropped() {
        part.writeBytes(ByteArray(1000))
        val url = serve { n, from, out -> if (n == 1) out.head("416 Range Not Satisfiable", 0) else out.rest(from) }
        fetch(url)
        assertArrayEquals(whole, part.readBytes())
    }

    @Test fun aPassingServerFaultIsTriedAgainAndAMissingFileIsNot() {
        fetch(serve { n, from, out -> if (n == 1) out.head("503 Busy", 0) else out.rest(from) })
        assertArrayEquals(whole, part.readBytes())
        close(); asked.clear()
        assertEquals(404, (failure(serve { _, _, out -> out.head("404 Not Found", 0) }) as ApkDownload.HttpError).code)
        assertEquals(1, asked.size)
    }

    @Test fun itStopsAfterFiveTriesAndTheLastUsesTheOtherConnection() {
        var last = 0
        val other = client.newBuilder().addInterceptor { last++; it.proceed(it.request()) }.build()
        val url = serve { _, _, out -> out.head("503 Busy", 0) }
        assertTrue(runCatching { fetch(url, other) }.exceptionOrNull() is ApkDownload.HttpError)
        assertEquals(5, asked.size)
        assertEquals(1, last)
    }

    @Test fun aFileThatCannotBeWrittenIsNotTheConnectionsFault() {
        part.mkdirs() // a folder in the file's place
        assertTrue(failure(serve { _, _, out -> out.rest(0) }) is ApkDownload.CouldNotSave)
        assertEquals(1, asked.size)
    }

    @Test fun stoppingEndsAHangingDownloadAtOnce() {
        val started = CountDownLatch(1)
        val hold = CountDownLatch(1)
        val url = serve { _, _, out -> out.rest(0, 1000); out.flush(); started.countDown(); hold.await(20, TimeUnit.SECONDS) }
        var thrown: Throwable? = null
        runBlocking {
            val job = launch(Dispatchers.Default) {
                try { ApkDownload.fetch(client, client, url, part, size, quick) } catch (e: Throwable) { thrown = e; throw e }
            }
            assertTrue(started.await(10, TimeUnit.SECONDS))
            withTimeout(3_000) { job.cancelAndJoin() }
        }
        hold.countDown()
        assertTrue(thrown is CancellationException)
        assertEquals(1, asked.size)
    }

    @Test fun whereAnAnswerStarts() {
        assertEquals(40L, ApkDownload.startOf("bytes 40-99/100"))
        assertNull(ApkDownload.startOf(null))
        assertEquals(40L, ApkDownload.startOf("bytes 40-99/*"))
        for (unclear in listOf("bytes */100", "40", "bytes 40-x", "bytes 40-39/100", "bytes 40-100/100")) assertNull(ApkDownload.startOf(unclear))
    }

    @Test fun theReasonIsTheRealOne() {
        fun why(e: Exception) = UpdateFailed.downloading(e).message!!
        val full = ApkDownload.CouldNotSave(IOException("write failed: ENOSPC (No space left on device)"))
        assertTrue("مساحة" in why(full))
        assertFalse("مساحة" in why(ApkDownload.CouldNotSave(IOException("write failed: EIO"))))
        assertTrue("النت" in why(java.net.UnknownHostException("github.com")))
        assertTrue("وقت طويل" in why(java.net.SocketTimeoutException("timeout")))
        assertTrue("اتقطع" in why(java.net.SocketException("Connection reset")))
        assertTrue("404" in why(ApkDownload.HttpError(404)))
        for (full2 in listOf("ENOSPC", "Failed to allocate 71292668 because only 5 allocatable", "Requested internal only, but not enough space")) {
            assertTrue("مساحة" in UpdateFailed.preparing(IOException(full2)).message!!)
        }
        assertFalse("مساحة" in UpdateFailed.preparing(IllegalStateException("closed")).message!!)
    }
}
