package com.myassistant.app.modules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every app tool a module names (a "tools:x" permission or nova.tool.call('x')) must still be registered in AppGraph.
 * Removing a tool from the app without its module leaves ready-made commands that always fail (the old "shortcuts").
 */
class ModuleToolNamesTest {

    private val modules = File("../modules").listFiles().orEmpty().filter { File(it, "manifest.json").exists() }.sortedBy { it.name }

    /** The names of the tools AppGraph registers, read from the source: the tools need Android to be created. */
    private val appTools: Set<String> by lazy {
        val main = File("src/main/java")
        val graph = File(main, "com/myassistant/app/AssistantApp.kt").readText()
        val lists = withoutComments(graph.substringAfter("private val actionTools = listOf(").substringBefore("val toolContext ="))
        val registered = Regex("""\b([A-Z]\w*Tool)\(""").findAll(lists).map { it.groupValues[1] }.toSet()
        val nameOf = main.walk().filter { it.extension == "kt" }.flatMap { f ->
            // Each class runs up to the next one, so a class without a name of its own never borrows its neighbour's.
            Regex("""^(?:\w+ )*class (\w+)""", RegexOption.MULTILINE).findAll(f.readText()).toList().let { found ->
                val text = f.readText()
                found.mapIndexedNotNull { i, c ->
                    val body = text.substring(c.range.first, found.getOrNull(i + 1)?.range?.first ?: text.length)
                    Regex("""override val name(?:: String)? = "(\w+)"""").find(body)?.let { c.groupValues[1] to it.groupValues[1] }
                }
            }
        }.toMap()
        assertEquals("registered tools whose name wasn't found in the source", emptySet<String>(), registered - nameOf.keys)
        registered.map { nameOf.getValue(it) }.toSet()
    }

    private fun withoutComments(s: String) = s.replace(Regex("""(?m)//.*$"""), "")

    /** The tools a module names that aren't in [known], plus calls whose name can't be checked. */
    private fun problems(manifest: ModuleManifest, js: String, known: Set<String>): List<String> {
        val allowed = manifest.permissions.filter { it.startsWith("tools:") }.map { it.removePrefix("tools:") }.filter { it != "*" }
        val calls = Regex("""\bnova\.tool\.call\(\s*(?:(['"])(\w+)\1)?""").findAll(js).map { it.groupValues[2] }.toList()
        return (allowed + calls.filter { it.isNotEmpty() }).distinct().filter { it !in known }.map { "${manifest.id}: no app tool '$it'" } +
            calls.filter { it.isEmpty() }.map { "${manifest.id}: nova.tool.call needs a literal tool name" }
    }

    @Test fun modulesOnlyNameToolsTheAppHas() {
        assertTrue("no modules found", modules.isNotEmpty())
        val found = modules.flatMap { d ->
            problems(ModuleManifest.parse(File(d, "manifest.json").readText()), File(d, "main.js").readText(), appTools)
        }
        assertEquals(emptyList<String>(), found)
    }

    @Test fun findsRemovedToolsInPermissionsAndCalls() {
        val m = ModuleManifest.parse("""{"id":"demo","name":"Demo","version":"1.0.0","api":1,"permissions":["net","tools:flashlight","tools:get_location"]}""")
        val js = "function a() { nova.tool.call('get_location', {}); nova.tool.call(\"set_volume\", {}); nova.tool.call(which, {}); }"
        assertTrue("get_location" in appTools)
        assertEquals(
            listOf("demo: no app tool 'flashlight'", "demo: no app tool 'set_volume'", "demo: nova.tool.call needs a literal tool name"),
            problems(m, js, appTools),
        )
    }
}
