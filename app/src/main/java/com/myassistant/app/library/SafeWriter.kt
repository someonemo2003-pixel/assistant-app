package com.myassistant.app.library

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Saves over a file in the library without ever risking what was in it. Android can't swap a file in someone else's
 * folder in one step, so: the old text is copied into Nova first, then a note of what is about to happen, then the file is
 * written, read back and compared. If the phone dies in the middle, [recover] puts the old text back the next time.
 *
 * [dir] is a folder of Nova's own; each library has its own part of it ([enter]). Calls take turns.
 */
class SafeWriter(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {
    private var home = dir
    private val jobs get() = File(home, "jobs").apply { mkdirs() }
    private val kept get() = File(home, "versions").apply { mkdirs() }

    /** From now on it's about the library called [root]: what waits for another one stays until that one is back. */
    @Synchronized fun enter(root: String) { home = File(dir, TextCodec.print(root.toByteArray()).take(24)) }

    /**
     * Writes [bytes] over [key] if it is still the version the user opened ([expected] is its [TextCodec.print]).
     * Returns the new print. On any problem the file is as it was.
     */
    @Synchronized fun save(tree: LibraryTree, key: String, expected: String, bytes: ByteArray): String {
        // It couldn't be read back afterwards, to check it or to undo it.
        if (bytes.size > MAX) throw LibraryException(LibraryProblem.TOO_BIG)
        val old = tree.read(key, MAX)
        if (TextCodec.print(old) != expected) throw LibraryException(LibraryProblem.CHANGED_OUTSIDE)
        val want = TextCodec.print(bytes)
        if (want == expected) return want
        val job = File(jobs, "${clock()}-${want.take(12)}")
        try {
            if (!job.mkdirs() || job.usableSpace < (old.size + bytes.size).toLong() * 2 + SPARE) throw LibraryException(LibraryProblem.NO_SPACE)
            write(File(job, OLD), old)
            write(File(job, NEW), bytes)
            // The note comes last: a job without one never touched the file.
            write(File(job, NOTE), JSONObject().put("key", key).put("old", expected).put("new", want).toString().toByteArray())
        } catch (e: Exception) {
            job.deleteRecursively()
            throw e as? LibraryException ?: LibraryException(LibraryProblem.NO_SPACE)
        }
        val failed = try {
            tree.overwrite(key, bytes)
            if (TextCodec.print(tree.read(key, MAX)) == want) null else LibraryProblem.FAILED
        } catch (e: LibraryException) { e.problem }
        if (failed == null) { finish(job, key); return want }
        settle(tree, job)
        throw LibraryException(failed)
    }

    /** What happened to the saves that were cut off. Call when the library opens, before anything is read. */
    @Synchronized fun recover(tree: LibraryTree): List<Recovered> = jobs.listFiles().orEmpty().sortedBy { it.name }.mapNotNull { settle(tree, it) }

    enum class Outcome {
        /** The new text was all there. */ SAVED,
        /** The old text is back, or was never touched. */ RESTORED,
        /** Someone else changed the file since: left alone, the old text is among the kept versions. */ LEFT,
    }
    data class Recovered(val key: String, val outcome: Outcome)

    /** Null = nothing to do, or the folder can't be reached now (tried again next time). */
    private fun settle(tree: LibraryTree, job: File): Recovered? {
        val note = runCatching { JSONObject(File(job, NOTE).readText()) }.getOrNull()
        val old = runCatching { File(job, OLD).readBytes() }.getOrNull()
        val new = runCatching { File(job, NEW).readBytes() }.getOrNull()
        if (note == null || old == null || new == null) { job.deleteRecursively(); return null }
        val key = note.getString("key")
        return try {
            val now = tree.read(key, MAX)
            val outcome = when {
                now.contentEquals(new) -> Outcome.SAVED
                now.contentEquals(old) -> Outcome.RESTORED
                torn(now, old, new) -> {
                    tree.overwrite(key, old)
                    if (!tree.read(key, MAX).contentEquals(old)) return null
                    Outcome.RESTORED
                }
                else -> Outcome.LEFT
            }
            if (outcome == Outcome.RESTORED) job.deleteRecursively() else finish(job, key)
            Recovered(key, outcome)
        } catch (e: LibraryException) {
            // Gone from the folder, or bigger than anything Nova writes: the text the user had stays in Nova.
            if (e.problem == LibraryProblem.NOT_FOUND || e.problem == LibraryProblem.TOO_BIG) { finish(job, key); Recovered(key, Outcome.LEFT) } else null
        }
    }

    /** The old text of a finished save is kept for a while. */
    private fun finish(job: File, key: String) {
        val mine = File(kept, TextCodec.print(key.toByteArray()).take(24)).apply { mkdirs() }
        val old = File(job, OLD)
        if (old.exists() && !old.renameTo(File(mine, clock().toString()))) return // still in its job: tried again next time
        job.deleteRecursively()
        mine.listFiles().orEmpty().sortedByDescending { it.name.toLongOrNull() ?: 0 }.drop(VERSIONS).forEach { it.delete() }
    }

    data class Version(val at: Long, val file: File)

    /** Earlier texts of a file, newest first. */
    @Synchronized fun versions(key: String): List<Version> = File(kept, TextCodec.print(key.toByteArray()).take(24)).listFiles().orEmpty()
        .mapNotNull { f -> f.name.toLongOrNull()?.let { Version(it, f) } }.sortedByDescending { it.at }

    /** The file has a new name; its earlier texts go with it. */
    @Synchronized fun renamed(from: String, to: String) {
        val a = File(kept, TextCodec.print(from.toByteArray()).take(24))
        val b = File(kept, TextCodec.print(to.toByteArray()).take(24))
        if (a.exists() && !b.exists()) a.renameTo(b)
    }

    private fun write(f: File, bytes: ByteArray) = FileOutputStream(f).use { it.write(bytes); it.flush(); runCatching { it.fd.sync() } }

    companion object {
        /** The largest text Nova opens to change. */
        const val MAX = 5 * 1024 * 1024
        const val VERSIONS = 3
        private const val SPARE = 1024L * 1024
        private const val OLD = "old"
        private const val NEW = "new"
        private const val NOTE = "job.json"

        /**
         * [now] is what a save of [new] over [old] looks like when it stops half way: the start of the new text, then what
         * was left of the old one. Anything else was written by someone else and isn't ours to put back.
         */
        fun torn(now: ByteArray, old: ByteArray, new: ByteArray): Boolean {
            var head = 0
            while (head < now.size && head < new.size && now[head] == new[head]) head++
            // Longer than the old text: only the new one can have made it so.
            if (now.size > old.size) return now.size == head
            if (now.size < old.size) return false
            var tail = now.size
            while (tail > 0 && now[tail - 1] == old[tail - 1]) tail--
            return tail <= head
        }
    }
}
