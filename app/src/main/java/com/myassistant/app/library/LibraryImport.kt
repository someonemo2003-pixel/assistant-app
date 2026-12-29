package com.myassistant.app.library

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/**
 * Files on their way into the library. What another app shares can be read only for a moment, so it is first copied into
 * Nova ([dir]) and written down; choosing where it goes, a rotation or a restart can then take as long as they like.
 * The file it came from is only ever read.
 */
class LibraryImport(private val dir: File) {
    class Source(val name: String?, val open: () -> InputStream?)

    /** A copy waiting in Nova. [problem] = it couldn't be read. */
    data class Waiting(val id: Long, val name: String, val size: Long, val print: String, val problem: LibraryProblem? = null)

    private val note get() = File(dir, "batch.json")
    /** The last id given. One is never given twice: the page still shows files that are done and gone from here. */
    private var last = 0L
    private fun file(id: Long) = File(dir, "$id.part")

    /** Copies them in, adding to what already waits. One that fails doesn't stop the others. */
    @Synchronized fun receive(sources: List<Source>): List<Waiting> {
        dir.mkdirs()
        val before = waiting()
        last = maxOf(last, before.maxOfOrNull { it.id } ?: 0)
        val new = sources.take((MOST - before.size).coerceAtLeast(0)).map { s ->
            val name = LibraryNames.clean(s.name, "ملف")
            val at = ++last
            try { copy(s, at, name) } catch (e: Exception) {
                file(at).delete()
                Waiting(at, name, 0, "", (e as? LibraryException)?.problem ?: if (e is SecurityException) LibraryProblem.NO_ACCESS else LibraryProblem.FAILED)
            }
        }
        return (before + new).also(::keep)
    }

    private fun copy(s: Source, id: Long, name: String): Waiting {
        val input = s.open() ?: throw LibraryException(LibraryProblem.NOT_FOUND)
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        input.use { from ->
            DigestOutputStream(file(id).outputStream(), digest).use { to ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = from.read(buf)
                    if (n < 0) break
                    size += n
                    if (size > LARGEST) throw LibraryException(LibraryProblem.TOO_BIG)
                    // The phone keeps some room for itself, and the copy into the folder needs as much again.
                    if (dir.usableSpace < SPARE + size) throw LibraryException(LibraryProblem.NO_SPACE)
                    to.write(buf, 0, n)
                }
            }
        }
        return Waiting(id, name, size, TextCodec.hex(digest.digest()))
    }

    /** What is still here from before, after a restart too. */
    @Synchronized fun waiting(): List<Waiting> = runCatching {
        val a = JSONArray(note.readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            Waiting(o.getLong("id"), o.getString("name"), o.getLong("size"), o.getString("print"), o.optString("problem").ifEmpty { null }?.let { p -> LibraryProblem.entries.firstOrNull { it.name == p } })
        }.filter { it.problem != null || file(it.id).length() == it.size }
    }.getOrDefault(emptyList())

    private fun keep(list: List<Waiting>) {
        if (list.isEmpty()) { clear(); return }
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("size", it.size).put("print", it.print).put("problem", it.problem?.name.orEmpty())) }
        val tmp = File(dir, "batch.tmp")
        tmp.writeText(a.toString())
        if (!tmp.renameTo(note)) { note.delete(); tmp.renameTo(note) }
    }

    /** Done with this one: its copy in Nova goes. */
    @Synchronized fun drop(id: Long) { file(id).delete(); keep(waiting().filter { it.id != id }) }
    @Synchronized fun clear() { dir.listFiles().orEmpty().forEach { it.delete() } }

    enum class Clash { NONE, /** The same content is in the library, or earlier in this batch. */ DUPLICATE, NAME_TAKEN }

    /** What stands in the way of each one in [folder], and a free name for it. */
    fun check(list: List<Waiting>, tree: LibraryTree, index: LibraryIndex, folder: String): Map<Long, Pair<Clash, String>> {
        val here = tree.list(folder).mapTo(ArrayList()) { it.name }
        val seen = HashSet<String>()
        return list.filter { it.problem == null }.associate { w ->
            val free = LibraryNames.free(w.name, here)
            // The index can be behind: a file it remembers may be gone, or changed since. One that can't be read isn't a twin.
            val twin = !seen.add(w.print) || index.same(w.print).any { k -> try { tree.find(k)?.size == w.size && tree.print(k) == w.print } catch (_: LibraryException) { false } }
            here += free
            w.id to ((if (twin) Clash.DUPLICATE else if (free != w.name) Clash.NAME_TAKEN else Clash.NONE) to free)
        }
    }

    /**
     * Puts one in the library as [name] and reads it back to be sure. It stays here until that worked, so it can be tried
     * again; nothing in the library is ever written over.
     */
    fun add(w: Waiting, tree: LibraryTree, folder: String, name: String): LibraryTree.Entry {
        val e = file(w.id).takeIf { it.exists() }?.inputStream()?.use { tree.newFile(folder, LibraryNames.check(name), it) } ?: throw LibraryException(LibraryProblem.NOT_FOUND)
        val whole = try { tree.print(e.key) == w.print } catch (_: LibraryException) { false }
        if (!whole) { runCatching { tree.delete(e.key) }; throw LibraryException(LibraryProblem.FAILED) }
        drop(w.id)
        return e
    }

    companion object {
        const val MOST = 200
        const val LARGEST = 300L * 1024 * 1024
        private const val SPARE = 100L * 1024 * 1024
    }
}
