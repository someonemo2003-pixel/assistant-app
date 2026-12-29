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
        val held = changing.holdCount
        val out = try {
            f.call(cx, scope, scope, arrayOf(arg))
        } finally {
            // A script stopped in the middle of a change (time limit) can't run its own unlock.
            while (changing.holdCount > held) changing.unlock()
        }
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

    /**
     * One module's functions run at the same time (its page, the chat, the Edge popup, its scheduled job). A change
     * that reads storage, edits it and writes it back holds this, so two of them can't undo each other.
     */
    private val changing = java.util.concurrent.locks.ReentrantLock()

    private inner class NativeCall : BaseFunction() {
        override fun call(cx: Context, scope: Scriptable, thisObj: Scriptable?, args: Array<out Any?>): Any {
            val name = args.getOrNull(0)?.let { Context.toString(it) }.orEmpty()
            val json = args.getOrNull(1)?.let { Context.toString(it) } ?: "{}"
            val deadline = cx.getThreadLocal(Deadline::class.java) as Deadline
            deadline.enterBridge()
            return try {
                when (name) {
                    "storage.lock" -> if (changing.tryLock(LOCK_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) "true" else "{\"error\":\"storage is busy\"}"
                    "storage.unlock" -> { if (changing.isHeldByCurrentThread) changing.unlock(); "true" }
                    else -> bridge.call(moduleId, name, json)
                }
            } catch (e: ScriptError) {
                throw e
            } catch (e: Exception) {
                "{\"error\":" + quote(e.message ?: e.javaClass.simpleName) + "}"
            } finally {
                deadline.leaveBridge()
            }
        }
    }

    // Rhino may replace the original throw with a message-less IllegalStateException
    // while unwinding doTopCall. Test the monotonic deadline again outside JS.
    private class Stop : Error()
    private class Deadline(timeoutMs: Long) {
        private val end = System.nanoTime() + timeoutMs * 1_000_000
        // An interruptible native wait must not consume the rest of a worker indefinitely.
        // Serialize cleanup with the timer so a reused IO thread never receives a late interrupt.
        private var owner: Thread? = null
        private var interrupted = false
        private var alarm: java.util.concurrent.ScheduledFuture<*>? = null

        @Synchronized fun enterBridge() {
            check()
            owner = Thread.currentThread()
            if (alarm == null) alarm = timers.schedule({
                synchronized(this) {
                    owner?.let {
                        interrupted = true
                        it.interrupt()
                    }
                }
            }, remaining(), java.util.concurrent.TimeUnit.NANOSECONDS)
        }

        @Synchronized fun leaveBridge() {
            owner = null
            if (interrupted) Thread.interrupted()
            check()
        }

        fun close() { alarm?.cancel(false) }
        fun remaining() = end - System.nanoTime()
        fun check() { if (remaining() <= 0) throw Stop() }
    }

    private fun timedOut() = ScriptError("Module $moduleId took too long and was stopped.")

    private fun <T> withContext(timeoutMs: Long = DEFAULT_TIMEOUT_MS, block: (Context) -> T): T {
        val cx = FACTORY.enterContext()
        val deadline = Deadline(timeoutMs)
        val previous = cx.getThreadLocal(Deadline::class.java)
        try {
            @Suppress("DEPRECATION")
            cx.optimizationLevel = -1 // interpreted: required on Android
            cx.languageVersion = Context.VERSION_ES6
            cx.instructionObserverThreshold = 10_000
            cx.putThreadLocal(Deadline::class.java, deadline)
            runCatching { cx.setClassShutter(ClassShutter { false }) } // already set on a reused context
            return try {
                block(cx).also { deadline.check() }
            } catch (e: Stop) {
                throw timedOut()
            } catch (e: IllegalStateException) {
                if (deadline.remaining() <= 0) throw timedOut()
                throw ScriptError("Module $moduleId: " + (e.message ?: "script execution failed"))
            } catch (e: ScriptError) {
                throw e
            } catch (e: org.mozilla.javascript.RhinoException) {
                throw ScriptError("Module $moduleId: ${e.details()?.takeIf { it.isNotBlank() } ?: e.message ?: e.javaClass.simpleName}")
            }
        } finally {
            deadline.close()
            if (previous == null) cx.removeThreadLocal(Deadline::class.java)
            else cx.putThreadLocal(Deadline::class.java, previous)
            Context.exit()
        }
    }

    companion object {
        private val timers = java.util.concurrent.ScheduledThreadPoolExecutor(1) { task ->
            Thread(task, "module-deadlines").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }

        const val DEFAULT_TIMEOUT_MS = 20_000L
        const val JOB_TIMEOUT_MS = 180_000L
        private const val LOCK_WAIT_MS = 5_000L

        /** Shared budget for blocking host operations as well as interpreted instructions. */
        internal fun budget(cap: Long): Long {
            val d = Context.getCurrentContext()?.getThreadLocal(Deadline::class.java) as? Deadline ?: return cap
            d.check()
            return minOf(cap, (d.remaining() / 1_000_000).coerceAtLeast(1))
        }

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
                d.check()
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
                set: function (key, value) { return __j('storage.set', { key: key, value: value === undefined ? null : value }); },
                lock: function (fn) { __j('storage.lock', {}); try { return fn(); } finally { __call('storage.unlock', '{}'); } }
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
              applock: {
                sync: function (o) { return __j('applock.sync', { search: ((o && o.searchApps) || []).map(String) }); }
              },
              notify: function (title, text, opts) { return __j('notify', { title: String(title), text: String(text || ''), opts: opts || null }); },
              log: function (m) { __call('log', JSON.stringify({ text: String(m) })); },
              refresh: function () { return __j('refresh', {}); },
              now: function () { return Date.now(); },
              sleep: function (ms) { return __j('sleep', { ms: ms || 0 }); }
            };
        """.trimIndent()
    }
}
