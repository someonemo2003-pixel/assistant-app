package com.myassistant.app.modules

import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.Script
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined

/**
 * Runs one module's JavaScript (Rhino, interpreted, sandboxed). The script sees only the `nova.*` API built by
 * [PRELUDE] on top of a single native function; no Java classes, files or threads are reachable. Every run has a
 * time limit. Pure JVM (no Android), so it is unit-tested.
 */
class ModuleScript(private val moduleId: String, source: String, private val bridge: Bridge) {

    /** What the script may ask the app for: one call name + JSON args → JSON/text result. */
    fun interface Bridge {
        fun call(moduleId: String, name: String, argsJson: String): String
    }

    class ScriptError(message: String) : Exception(message)

    private val compiled: Script = withContext { cx -> cx.compileString(PRELUDE + "\n" + source, "$moduleId/main.js", 1, null) }

    /** Calls the global function [function] with one argument (a JSON object) and returns its result as text. */
    fun invoke(function: String, argsJson: String = "{}", timeoutMs: Long = DEFAULT_TIMEOUT_MS): String = withContext(timeoutMs) { cx ->
        val scope = cx.initSafeStandardObjects()
        ScriptableObject.putProperty(scope, "__call", NativeCall())
        compiled.exec(cx, scope)
        val f = ScriptableObject.getProperty(scope, function) as? Function
            ?: throw ScriptError("Module $moduleId has no function '$function'.")
        val json = ScriptableObject.getProperty(scope, "JSON") as Scriptable
        val parse = ScriptableObject.getProperty(json, "parse") as Function
        val arg = parse.call(cx, scope, json, arrayOf(argsJson.ifBlank { "{}" }))
        val out = f.call(cx, scope, scope, arrayOf(arg))
        when (out) {
            null, is Undefined -> ""
            is String -> out
            is Number, is Boolean -> Context.toString(out)
            else -> {
                val stringify = ScriptableObject.getProperty(json, "stringify") as Function
                Context.toString(stringify.call(cx, scope, json, arrayOf(out)))
            }
        }
    }

    /** True if the script defines a global function with this name. */
    fun has(function: String): Boolean = withContext { cx ->
        val scope = cx.initSafeStandardObjects()
        ScriptableObject.putProperty(scope, "__call", NativeCall())
        compiled.exec(cx, scope)
        ScriptableObject.getProperty(scope, function) is Function
    }

    private inner class NativeCall : BaseFunction() {
        override fun call(cx: Context, scope: Scriptable, thisObj: Scriptable?, args: Array<out Any?>): Any {
            val name = args.getOrNull(0)?.let { Context.toString(it) }.orEmpty()
            val json = args.getOrNull(1)?.let { Context.toString(it) } ?: "{}"
            return try {
                bridge.call(moduleId, name, json)
            } catch (e: ScriptError) {
                throw e
            } catch (e: Exception) {
                "{\"error\":" + quote(e.message ?: e.javaClass.simpleName) + "}"
            }
        }
    }

    private class Deadline(val at: Long)

    private fun <T> withContext(timeoutMs: Long = DEFAULT_TIMEOUT_MS, block: (Context) -> T): T {
        val cx = FACTORY.enterContext()
        try {
            @Suppress("DEPRECATION")
            cx.optimizationLevel = -1 // interpreted: required on Android
            cx.languageVersion = Context.VERSION_ES6
            cx.instructionObserverThreshold = 10_000
            cx.putThreadLocal(Deadline::class.java, Deadline(System.currentTimeMillis() + timeoutMs))
            runCatching { cx.setClassShutter(ClassShutter { false }) } // already set on a reused context
            return try {
                block(cx)
            } catch (e: ScriptError) {
                throw e
            } catch (e: org.mozilla.javascript.RhinoException) {
                throw ScriptError("Module $moduleId: ${e.details() ?: e.message}")
            }
        } finally {
            Context.exit()
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 20_000L

        /** JSON string literal (no org.json, so this class runs in plain JVM tests). */
        fun quote(s: String): String = buildString {
            append('"')
            for (c in s) when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append(String.format("\\u%04x", c.code)) else append(c)
            }
            append('"')
        }

        private val FACTORY = object : ContextFactory() {
            override fun observeInstructionCount(cx: Context, instructionCount: Int) {
                val d = cx.getThreadLocal(Deadline::class.java) as? Deadline ?: return
                if (System.currentTimeMillis() > d.at) throw ScriptError("Module took too long and was stopped.")
            }
        }

        /** The whole API a module sees. Everything goes through __call(name, json). */
        val PRELUDE = """
            var __j = function (name, args) {
              var r = __call(name, JSON.stringify(args || {}));
              var v; try { v = JSON.parse(r); } catch (e) { return r; }
              if (v && typeof v === 'object' && v.error) throw new Error(v.error);
              return v;
            };
            var nova = {
              http: {
                get: function (url, headers) { return __j('http', { method: 'GET', url: url, headers: headers || {} }); },
                post: function (url, body, headers) {
                  return __j('http', { method: 'POST', url: url, body: typeof body === 'string' ? body : JSON.stringify(body), headers: headers || {} });
                },
                json: function (url, headers) { var r = __j('http', { method: 'GET', url: url, headers: headers || {} }); return JSON.parse(r.body); }
              },
              ai: { ask: function (prompt, opts) { return __j('ai', { prompt: String(prompt), opts: opts || {} }); } },
              tool: { call: function (name, args) { return __j('tool', { name: name, args: args || {} }); } },
              storage: {
                get: function (key) { return __j('storage.get', { key: key }); },
                set: function (key, value) { return __j('storage.set', { key: key, value: value === undefined ? null : value }); }
              },
              memory: { search: function (q, n) { return __j('memory', { query: String(q), limit: n || 8 }); } },
              settings: { get: function (key) { return __j('settings.get', { key: String(key) }); } },
              reply: {
                away: function (chat, group) { return __j('reply.away', { chat: String(chat), group: !!group }); },
                allowed: function (chat, group) { return __j('reply.allowed', { chat: String(chat), group: !!group }); },
                send: function (chat, text, group, app, key, delay) { return __j('reply.send', { chat: String(chat), text: String(text), group: !!group, app: app || 'whatsapp', key: key || '', delay: delay || 0 }); },
                log: function (n) { return __j('reply.log', { limit: n || 30 }); },
                answered: function (chat, since, key) { return __j('reply.answered', { chat: String(chat), since: since || 0, key: key || '' }); }
              },
              replies: { similar: function (chat, text, n) { return __j('replies.similar', { chat: String(chat), text: String(text), limit: n || 5 }); } },
              status: function () { return __j('status', {}); },
              browser: {
                profiles: function () { return __j('browser.profiles', {}); },
                tabs: function (profile) { return __j('browser.tabs', { profile: profile || '' }); },
                run: function (cmd, args, profile, timeout) { return __j('browser.run', { cmd: String(cmd), args: args || {}, profile: profile || '', timeout: timeout || 20000 }); },
                code: function (renew) { return __j('browser.code', { 'new': !!renew }); },
                visits: function (query, hours, limit) { return __j('browser.visits', { query: query || '', hours: hours || 24, limit: limit || 50 }); },
                diagnose: function () { return __j('browser.diagnose', {}); }
              },
              messages: {
                recent: function (chat, n) { return __j('messages', { chat: String(chat), limit: n || 12 }); },
                inbox: function (hours, app) { return __j('messages.inbox', { hours: hours || 24, app: app === undefined ? 'whatsapp' : app }); }
              },
              strict: {
                status: function () { return __j('strict.status', {}); },
                start: function (minutes) { return __j('strict.start', { minutes: Math.round(+minutes || 0) }); },
                configure: function (o) { o = o || {}; return __j('strict.configure', { whatsapp: o.whatsapp !== false, telegram: o.telegram !== false, quran: o.quran !== false, docs: o.docs !== false, extra: o.extra || [], sessions: o.sessions || [] }); }
              },
              telegram: {
                status: function () { return __j('telegram.status', {}); },
                filterOn: function () { return __j('telegram.filter_on', {}); },
                chats: function () { return __j('telegram.chats', {}); },
                chat: function (id) { return __j('telegram.chat', { id: id }); },
                leave: function (id) { return __j('telegram.leave', { id: id }); },
                blockBot: function (id) { return __j('telegram.block_bot', { id: id }); },
                packs: function () { return __j('telegram.packs', {}); },
                removePack: function (id) { return __j('telegram.remove_pack', { id: String(id) }); },
                report: function (o) { return __j('telegram.report', o || {}); }
              },
              phone: {
                nights: function () { return __j('phone.nights', {}); }
              },
              adult: {
                matches: function (text) { return (__j('adult.matches', { text: String(text || '') }) || {}).adult === true; },
                strict: function (source) { return __j('adult.strict', { source: String(source || '') }); }
              },
              block: {
                apps: function (list) { return __j('block.apps', { items: (list || []).map(String) }); },
                sites: function () { return __j('block.sites', {}); }
              },
              notify: function (title, text, opts) { return __j('notify', { title: String(title), text: String(text || ''), opts: opts || null }); },
              log: function (m) { __call('log', JSON.stringify({ text: String(m) })); },
              now: function () { return Date.now(); },
              sleep: function (ms) { return __j('sleep', { ms: ms || 0 }); }
            };
        """.trimIndent()
    }
}
