package com.myassistant.app.update

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * Downloads the update APK in parts: a cut download carries on from where it stopped, by itself. `expected` is the size
 * GitHub lists for the APK; 0 or less means unknown, and then the finished file's size can't be checked.
 */
object ApkDownload {
    /** The waits between the tries. */
    val WAITS_MS = listOf(2_000L, 5_000L, 10_000L, 20_000L)

    /** A part bigger than the APK can't be a piece of it: start over. */
    fun keepPart(partLength: Long, expected: Long): Boolean = expected <= 0 || partLength <= expected

    /** Whether anything is left to download. */
    fun needsMore(partLength: Long, expected: Long): Boolean = expected <= 0 || partLength < expected

    /** The Range header to ask for the rest (null = from the start). */
    fun range(partLength: Long): String? = if (partLength > 0) "bytes=$partLength-" else null

    /** The finished file may be installed only when it's exactly the listed size (when that's known). */
    fun isComplete(length: Long, expected: Long): Boolean = expected <= 0 || length == expected

    private val CONTENT_RANGE = Regex("""bytes (\d+)-(\d+)/(\d+|\*)""")

    /** Where the bytes of a 206 answer start, from its Content-Range ("bytes 40-99/100"); null when it doesn't say clearly. */
    internal fun startOf(contentRange: String?): Long? {
        val (from, to, total) = CONTENT_RANGE.matchEntire(contentRange.orEmpty().trim())?.destructured ?: return null
        val start = from.toLongOrNull() ?: return null
        val end = to.toLongOrNull() ?: return null
        return start.takeIf { it <= end && (total == "*" || end < (total.toLongOrNull() ?: 0)) }
    }

    /** Worth another try by itself: the connection's fault or the server's passing one, not a full phone or a missing file. */
    internal fun passing(e: Throwable): Boolean = when (e) {
        is CouldNotSave -> false
        // A server that isn't who it says it is won't be the next time either.
        is SSLPeerUnverifiedException -> false
        is SSLHandshakeException -> generateSequence<Throwable>(e) { it.cause }.take(8).none { it is CertificateException }
        is HttpError -> e.code == 408 || e.code == 429 || e.code >= 500
        is IOException -> true
        else -> false
    }

    /**
     * Gets the whole of [url] into [part], trying again after each of [waits] while the fault is a passing one. The last
     * try goes through [lastClient], the most compatible connection. Throws what the last try threw.
     */
    suspend fun fetch(
        client: OkHttpClient, lastClient: OkHttpClient, url: String, part: File, expected: Long, waits: List<Long> = WAITS_MS,
    ) {
        for (i in 0..waits.size) {
            try {
                return once(if (i < waits.size) client else lastClient, url, part, expected)
            } catch (e: Exception) {
                // Stopped by the owner or the system: a closed connection isn't a fault then.
                currentCoroutineContext().ensureActive()
                if (i == waits.size || !passing(e)) throw e
            }
            delay(waits[i])
        }
    }

    private suspend fun once(client: OkHttpClient, url: String, part: File, expected: Long) {
        if (!keepPart(part.length(), expected)) part.delete()
        if (needsMore(part.length(), expected)) {
            val have = part.length()
            val call = client.newCall(Request.Builder().url(url).apply { range(have)?.let { header("Range", it) } }.build())
            closedWhenCancelled(call) { call.execute().use { save(it, part, have, expected) } }
        }
        if (!isComplete(part.length(), expected)) throw Incomplete()
    }

    /** Runs [work] to its end, so nothing writes to the file afterwards; stopping closes the connection, which ends it at once. */
    private suspend fun closedWhenCancelled(call: Call, work: () -> Unit) = withContext(Dispatchers.IO) {
        coroutineScope {
            // Started here and now, so a stop can't come before it is watching.
            val watch = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { call.cancel() } }
            try { work() } finally { watch.cancelAndJoin() }
        }
    }

    private fun save(resp: Response, part: File, have: Long, expected: Long) {
        when {
            resp.code == 206 -> {
                // Bytes from another place, or from who knows where, would spoil the file.
                if (startOf(resp.header("Content-Range")) != have) { part.delete(); throw Incomplete() }
                write(resp, part, append = true)
            }
            // Nothing after what is here: it's all there, or (when the size says it isn't) this part is no use.
            resp.code == 416 && have > 0 -> if (expected > 0) { part.delete(); throw Incomplete() }
            resp.isSuccessful -> write(resp, part, append = false) // no resume: from the start
            else -> throw HttpError(resp.code)
        }
    }

    private fun write(resp: Response, part: File, append: Boolean) {
        val from = (resp.body ?: throw Incomplete()).byteStream()
        val out = saving { FileOutputStream(part, append) }
        try {
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                saving { out.write(buffer, 0, n) }
            }
        } finally {
            runCatching { out.close() }
        }
    }

    private inline fun <T> saving(block: () -> T): T = try { block() } catch (e: IOException) { throw CouldNotSave(e) }

    class HttpError(val code: Int) : IOException("HTTP $code")
    class Incomplete : IOException("incomplete download")

    /** The phone's storage, not the connection. */
    class CouldNotSave(cause: IOException) : IOException("could not write the file", cause)
}
