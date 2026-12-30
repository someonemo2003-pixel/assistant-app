package com.myassistant.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

object Http {

    /** Tries IPv4 addresses first: some mobile networks have IPv6 routes that stall. */
    private val ipv4First = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            return all.filterIsInstance<Inet4Address>() + all.filterNot { it is Inet4Address }
        }
    }

    /** IPv4 only, used for the retry. */
    private val ipv4Only = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            Dns.SYSTEM.lookup(hostname).filterIsInstance<Inet4Address>().ifEmpty { Dns.SYSTEM.lookup(hostname) }
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .dns(ipv4First)
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        // Whole request at most 100 s: a provider that hangs must not block Nova for minutes.
        .callTimeout(100, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** For big files: the same connection settings, without the 100 s limit on the whole request (that cut long downloads). */
    val downloads: OkHttpClient = client.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    /** Plain HTTP/1.1 over IPv4: the most compatible setup, for networks that break HTTP/2. */
    private val fallbackClient: OkHttpClient = client.newBuilder()
        .dns(ipv4Only)
        .protocols(listOf(Protocol.HTTP_1_1))
        .build()

    /** The same most compatible setup for big files: the last try of a download that keeps failing. */
    val downloadsFallback: OkHttpClient = downloads.newBuilder().dns(ipv4Only).protocols(listOf(Protocol.HTTP_1_1)).build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun postJson(url: String, headers: Map<String, String>, body: JSONObject): JSONObject {
        val payload = body.toString()
        return request(headers) { Request.Builder().url(url).post(payload.toRequestBody(jsonType)) }
    }

    suspend fun getJson(url: String, headers: Map<String, String>): JSONObject =
        request(headers) { Request.Builder().url(url).get() }

    private suspend fun request(headers: Map<String, String>, newRequest: () -> Request.Builder): JSONObject =
        withContext(Dispatchers.IO) {
            val build = {
                val b = try {
                    newRequest()
                } catch (e: IllegalArgumentException) {
                    throw ProviderException("رابط غير صالح")
                }
                headers.forEach { (k, v) -> b.header(k, v) }
                b.build()
            }
            val (code, text) = try {
                execute(client, build())
            } catch (first: IOException) {
                // A slow provider: don't wait all over again, let the next provider answer.
                if (first is java.io.InterruptedIOException) throw ProviderException("تعذّر الاتصال: ${describe(first)}")
                // One more try with the most compatible connection settings.
                try {
                    execute(fallbackClient, build())
                } catch (second: IOException) {
                    throw ProviderException("تعذّر الاتصال: ${describe(second)}")
                }
            }
            if (code !in 200..299) throw ProviderException("HTTP $code: ${errorMessage(text)}")
            try {
                JSONObject(text)
            } catch (e: JSONException) {
                throw ProviderException("رد غير مفهوم من الخادم")
            }
        }

    // Keep cancellation wired until the response body (including SSE) is consumed, not just headers.
    internal suspend fun <T> exchange(call: Call, read: (Response) -> T): T = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWith(Result.failure(e))
            override fun onResponse(call: Call, response: Response) {
                cont.resumeWith(runCatching {
                    response.use {
                        cont.context[ModelAttempt]?.let { attempt ->
                            attempt.quota = Quota.read(it.headers, it.code, System.currentTimeMillis())
                            if (it.code == 429) throw RateLimited()
                            if (attempt.firstByte == null && it.body?.source()?.request(1) == true) {
                                attempt.firstByte = attempt.elapsed()
                            }
                        }
                        read(it)
                    }
                })
            }
        })
    }

    private suspend fun execute(c: OkHttpClient, request: Request): Pair<Int, String> =
        exchange(c.newCall(request)) { r ->
            r.code to r.body?.string().orEmpty()
        }

    private fun describe(e: IOException): String {
        val type = e.javaClass.simpleName
        val msg = e.message.orEmpty()
        return when {
            type.contains("UnknownHost") -> "مفيش إنترنت أو الـ DNS مش شغال"
            type.contains("Timeout", ignoreCase = true) || msg.contains("timeout", ignoreCase = true) ->
                "السيرفر مردّش في الوقت ($type)"
            else -> "$type ${msg.take(120)}"
        }
    }

    private fun errorMessage(text: String): String {
        val msg = try {
            when (val e = JSONObject(text).opt("error")) {
                is JSONObject -> e.optString("message", text)
                is String -> e
                else -> text
            }
        } catch (_: Exception) {
            text
        }
        return msg.take(300)
    }
}
