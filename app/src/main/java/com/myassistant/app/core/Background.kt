package com.myassistant.app.core

import android.content.BroadcastReceiver
import android.content.Context
import com.myassistant.app.update.Reporter
import java.util.concurrent.Executors

/**
 * Short jobs that must not run on the main thread. They share a pool of reused threads (instead of a new thread each
 * time), and a job that fails is saved as a fault for the 3-day report instead of disappearing. Long loops that live
 * as long as a service (the DNS reader, the Edge bridge) keep their own threads.
 */
object Background {
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "nova-bg").apply { isDaemon = true } }

    /** Runs [block] off the main thread; if it throws, the fault is kept under [what]. */
    fun run(ctx: Context, what: String, block: () -> Unit) {
        val app = ctx.applicationContext
        pool.execute {
            try { block() } catch (e: Exception) { Reporter.report(app, what, e) }
        }
    }

    /** The same for a receiver that called goAsync(): [pending] is always finished. */
    fun finish(ctx: Context, what: String, pending: BroadcastReceiver.PendingResult, block: () -> Unit) =
        run(ctx, what) { try { block() } finally { pending.finish() } }

    /** For the fault reporter itself (no reporting, or a broken report would report itself). */
    internal fun quiet(block: () -> Unit) = pool.execute { runCatching(block) }
}
