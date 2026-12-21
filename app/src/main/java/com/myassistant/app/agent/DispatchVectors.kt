package com.myassistant.app.agent

import com.myassistant.app.semantic.EmbedKind
import com.myassistant.app.semantic.Vectors
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** Disposable, versioned embeddings of public tool descriptions and classifier examples only. */
internal class DispatchVectors(private val dir: File) {
    private val ready = ConcurrentHashMap<String, FloatArray>()

    fun get(key: String): FloatArray? = ready[key]

    // Called by a single background warmer, never from the request path.
    suspend fun warm(key: String, embed: suspend () -> FloatArray?) {
        if (ready.containsKey(key)) return
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val file = File(dir, java.math.BigInteger(1, digest).toString(16))
        val cached = runCatching {
            if (file.length() == Vectors.DIM * 4L) Vectors.fromBytes(file.readBytes()) else null
        }.getOrNull()
        if (cached != null && cached.all { it.isFinite() }) {
            ready[key] = cached
            return
        }
        val vector = embed() ?: return
        ready[key] = vector
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, file.name + ".tmp")
            tmp.writeBytes(Vectors.toBytes(vector))
            tmp.renameTo(file)
        }
    }

    companion object {
        fun key(name: String, text: String, kind: EmbedKind) = "$kind:$name:$text"
    }
}
