package com.myassistant.app.library

import java.io.InputStream

/** A folder in memory that can fail the way a phone's does, for tests. */
class MemoryTree : LibraryTree {
    val files = LinkedHashMap<String, ByteArray>()
    val folders = linkedSetOf("")
    /** The next [overwrite] stops after this many bytes (cut off, as when the phone dies), and [dead] stays on. */
    var dieAfter: Int? = null
    /** Dies after writing everything, before the end is cut. */
    var dead = false
    var cannotOverwrite = false
    var broken = setOf<String>()
    var reads = 0
    var time = 1_000L
    private val times = HashMap<String, Long>()

    fun put(key: String, text: String) = put(key, text.toByteArray())
    fun put(key: String, b: ByteArray) {
        var f = LibraryTree.parent(key)
        while (f.isNotEmpty()) { folders += f; f = LibraryTree.parent(f) }
        files[key] = b; times[key] = ++time
    }

    private fun fail(p: LibraryProblem): Nothing = throw LibraryException(p)
    private fun alive() { if (dead) fail(LibraryProblem.NO_ACCESS) }
    private fun entry(key: String) = if (key in folders) LibraryTree.Entry(key, LibraryTree.name(key), true, 0, 0)
        else files[key]?.let { LibraryTree.Entry(key, LibraryTree.name(key), false, it.size.toLong(), times[key] ?: 0) }

    override fun list(folder: String): List<LibraryTree.Entry> {
        alive(); if (folder in closed) fail(LibraryProblem.FAILED); if (folder !in folders) fail(LibraryProblem.NOT_FOUND)
        return (folders.filter { it.isNotEmpty() } + files.keys).filter { LibraryTree.parent(it) == folder && !LibraryTree.name(it).startsWith('.') }.mapNotNull(::entry)
    }
    override fun count(key: String): LibraryTree.Contents { alive(); entry(key) ?: fail(LibraryProblem.NOT_FOUND); return LibraryTree.Contents(files.keys.count { LibraryTree.inside(it, key) }, folders.count { it.isNotEmpty() && LibraryTree.inside(it, key) }) }
    override fun find(key: String): LibraryTree.Entry? { alive(); return entry(key) }
    override fun read(key: String, max: Int): ByteArray { alive(); reads++; if (key in broken) fail(LibraryProblem.FAILED); val b = files[key] ?: fail(LibraryProblem.NOT_FOUND); if (b.size > max) fail(LibraryProblem.TOO_BIG); return b.copyOf() }
    override fun head(key: String, max: Int): ByteArray { alive(); return (files[key] ?: fail(LibraryProblem.NOT_FOUND)).let { it.copyOf(minOf(max, it.size)) } }
    override fun print(key: String): String = TextCodec.print(read(key, Int.MAX_VALUE))
    /** Folders that can't be listed. */
    var closed = setOf<String>()
    /** Every new file loses its last letter on the way. */
    var damages = false
    private fun free(key: String) { if ((files.keys + folders).any { it.equals(key, true) }) fail(LibraryProblem.NAME_TAKEN) }
    override fun newFolder(folder: String, name: String): LibraryTree.Entry { alive(); val k = LibraryTree.child(folder, name); free(k); folders += k; return entry(k)!! }
    override fun newFile(folder: String, name: String, from: InputStream): LibraryTree.Entry { alive(); val k = LibraryTree.child(folder, name); free(k); put(k, from.readBytes().let { if (damages) it.copyOf(it.size - 1) else it }); return entry(k)!! }

    override fun overwrite(key: String, bytes: ByteArray) {
        alive()
        if (cannotOverwrite) fail(LibraryProblem.UNSUPPORTED)
        val old = files[key] ?: fail(LibraryProblem.NOT_FOUND)
        val n = dieAfter
        if (n != null) { put(key, bytes.copyOf(minOf(n, bytes.size)) + old.drop(minOf(n, bytes.size)).toByteArray()); dieAfter = null; dead = true; fail(LibraryProblem.FAILED) }
        put(key, bytes.copyOf())
    }

    private fun relocate(from: String, to: String) {
        for (k in files.keys.filter { LibraryTree.inside(it, from) }) { val b = files.remove(k)!!; put(to + k.removePrefix(from), b) }
        for (k in folders.filter { it.isNotEmpty() && LibraryTree.inside(it, from) }) { folders -= k; folders += to + k.removePrefix(from) }
    }
    override fun rename(key: String, name: String): LibraryTree.Entry { alive(); val to = LibraryTree.child(LibraryTree.parent(key), name); if (!to.equals(key, true)) free(to); relocate(key, to); return entry(to)!! }
    override fun move(key: String, folder: String): LibraryTree.Entry { alive(); if (LibraryTree.inside(folder, key)) fail(LibraryProblem.BAD_NAME); val to = LibraryTree.child(folder, LibraryTree.name(key)); free(to); relocate(key, to); return entry(to)!! }
    override fun delete(key: String) { alive(); files.keys.removeAll { LibraryTree.inside(it, key) }; folders.removeAll { it.isNotEmpty() && LibraryTree.inside(it, key) } }
}
