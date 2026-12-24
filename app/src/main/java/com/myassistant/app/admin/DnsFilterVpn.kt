package com.myassistant.app.admin

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.content.edit
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * The family DNS filter as a tiny local VPN. Android won't let Nova set the phone-wide Private DNS while other users
 * exist (the Twin space with the WhatsApp/Telegram copies), so this does it another way: only DNS questions go into
 * this VPN — nothing else — and they're answered by Cloudflare's family filter (no porn, no malware). Always-on (set
 * as device owner) and the user can't turn it off. If it ever stops answering, it turns itself off for a few minutes
 * so the internet never stays broken, and comes back.
 */
class DnsFilterVpn : VpnService() {
    companion object {
        private const val ADDR = "10.111.222.1"
        private const val DNS = "10.111.222.2"
        private val UPSTREAM = listOf("1.1.1.3", "1.0.0.3") // Cloudflare for Families: malware + adult content blocked
        private val ok = AtomicLong(0)
        private val fails = AtomicInteger(0)
        @Volatile var running = false
            private set

        private fun prefs(ctx: Context) = ctx.getSharedPreferences("dns_vpn", Context.MODE_PRIVATE)

        /** True when the phone-wide family DNS (Private DNS) is set: then this VPN must NOT run (with both, every lookup failed). */
        fun phoneWideDnsOn(ctx: Context): Boolean = Build.VERSION.SDK_INT >= 29 && runCatching {
            val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
            val a = DeviceOwner.admin(ctx)
            dpm.getGlobalPrivateDnsMode(a) == DevicePolicyManager.PRIVATE_DNS_MODE_PROVIDER_HOSTNAME && dpm.getGlobalPrivateDnsHost(a) == ProtectionLock.DNS_HOST
        }.getOrDefault(false)

        /** Off for good (the phone-wide DNS does the job). */
        fun stop(ctx: Context) {
            runCatching {
                val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
                if (dpm.getAlwaysOnVpnPackage(DeviceOwner.admin(ctx)) == ctx.packageName) dpm.setAlwaysOnVpnPackage(DeviceOwner.admin(ctx), null, false)
            }
            runCatching { ctx.startService(Intent(ctx, DnsFilterVpn::class.java).setAction("stop")) }
            prefs(ctx).edit { putString("last", "off: phone-wide DNS is on") }
        }

        /** Turns it on as the phone's always-on VPN (device owner), unless it's resting after a failure. */
        fun ensure(ctx: Context): String {
            if (!DeviceOwner.isOwner(ctx)) return "not device owner"
            if (phoneWideDnsOn(ctx)) { stop(ctx); return "off: phone-wide DNS is on" }
            if (System.currentTimeMillis() < prefs(ctx).getLong("rest_until", 0)) return "resting after a failure"
            val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
            val admin = DeviceOwner.admin(ctx)
            return runCatching {
                if (dpm.getAlwaysOnVpnPackage(admin) != ctx.packageName) dpm.setAlwaysOnVpnPackage(admin, ctx.packageName, false)
                if (!running) runCatching { ctx.startService(Intent(ctx, DnsFilterVpn::class.java)) }
                "on"
            }.getOrElse { "${it.javaClass.simpleName}: ${it.message}" }.also { prefs(ctx).edit { putString("last", it) } }
        }

        fun status(ctx: Context): org.json.JSONObject = org.json.JSONObject()
            .put("running", running)
            .put("lastAnswerAgoSec", if (ok.get() == 0L) -1 else (System.currentTimeMillis() - ok.get()) / 1000)
            .put("ensure", prefs(ctx).getString("last", ""))
            .put("restUntil", prefs(ctx).getLong("rest_until", 0))
            .put("lastProblem", prefs(ctx).getString("problem", ""))
    }

    private var tun: ParcelFileDescriptor? = null
    private var reader: Thread? = null
    private val workers = Workers(6)
    private val writeLock = Any()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop" || phoneWideDnsOn(this)) { stopAll(); return START_NOT_STICKY }
        if (tun == null) start()
        return START_STICKY
    }

    private fun start() {
        val b = Builder().setSession("Nova — فلتر عائلي")
            .addAddress(ADDR, 32)
            .addDnsServer(DNS)
            .addRoute(DNS, 32) // only DNS comes in here; every other packet goes the normal way
            .setBlocking(true)
        runCatching { b.addDisallowedApplication(packageName) } // Nova's own lookups go straight out
        if (android.os.Build.VERSION.SDK_INT >= 29) b.setMetered(false)
        val t = runCatching { b.establish() }.getOrNull() ?: run { problem("establish failed"); stopSelf(); return }
        tun = t
        running = true
        ok.set(System.currentTimeMillis())
        fails.set(0)
        val fd = t.fileDescriptor
        val input = FileInputStream(fd)
        val output = FileOutputStream(fd)
        val pool = workers.open()
        reader = Thread {
            val buf = ByteArray(32767)
            while (running) {
                val n = try { input.read(buf) } catch (e: Exception) { if (running) problem("read: ${e.message}"); break }
                if (n <= 0) continue
                val pkt = buf.copyOf(n)
                // After stopAll() the pool is shut down: a packet read in that moment is dropped, not a crash.
                try { pool.execute { runCatching { answer(pkt, output) } } } catch (e: java.util.concurrent.RejectedExecutionException) { break }
            }
        }.apply { name = "nova-dns"; start() }
        watchdog()
    }

    /** One DNS question (IPv4/UDP to our DNS address, port 53) → the family filter → the answer written back. */
    private fun answer(p: ByteArray, out: FileOutputStream) {
        if (p.size < 28 || (p[0].toInt() shr 4) != 4 || p[9].toInt() != 17) return
        val ihl = (p[0].toInt() and 0x0F) * 4
        if (p.size < ihl + 8) return
        val dstPort = ((p[ihl + 2].toInt() and 0xFF) shl 8) or (p[ihl + 3].toInt() and 0xFF)
        if (dstPort != 53) return
        val srcPort = ((p[ihl].toInt() and 0xFF) shl 8) or (p[ihl + 1].toInt() and 0xFF)
        val udpLen = ((p[ihl + 4].toInt() and 0xFF) shl 8) or (p[ihl + 5].toInt() and 0xFF)
        val query = p.copyOfRange(ihl + 8, minOf(p.size, ihl + udpLen))
        var reply: ByteArray? = null
        for (server in UPSTREAM) {
            reply = runCatching {
                DatagramSocket().use { s ->
                    protect(s)
                    s.soTimeout = 2500
                    s.send(DatagramPacket(query, query.size, InetAddress.getByName(server), 53))
                    val rb = ByteArray(4096)
                    val rp = DatagramPacket(rb, rb.size)
                    s.receive(rp)
                    rb.copyOf(rp.length)
                }
            }.getOrNull()
            if (reply != null) break
        }
        if (reply == null) { fails.incrementAndGet(); return }
        ok.set(System.currentTimeMillis())
        fails.set(0)
        // IPv4 + UDP header back to the asker: from our DNS address:53 to their address:port.
        val total = 20 + 8 + reply.size
        val r = ByteArray(total)
        r[0] = 0x45; r[2] = (total shr 8).toByte(); r[3] = total.toByte()
        r[8] = 64; r[9] = 17
        System.arraycopy(p, 16, r, 12, 4) // src = the asked DNS address
        System.arraycopy(p, 12, r, 16, 4) // dst = the asker
        var sum = 0
        for (i in 0 until 20 step 2) sum += ((r[i].toInt() and 0xFF) shl 8) or (r[i + 1].toInt() and 0xFF)
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        val ck = sum.inv() and 0xFFFF
        r[10] = (ck shr 8).toByte(); r[11] = ck.toByte()
        r[20] = 0; r[21] = 53
        r[22] = (srcPort shr 8).toByte(); r[23] = srcPort.toByte()
        r[24] = ((8 + reply.size) shr 8).toByte(); r[25] = (8 + reply.size).toByte()
        // UDP checksum 0 = none (allowed on IPv4).
        System.arraycopy(reply, 0, r, 28, reply.size)
        synchronized(writeLock) { out.write(r) }
    }

    /** If questions stop getting answers for 30 seconds, step aside for 5 minutes (the internet must never stay down). */
    private fun watchdog() {
        Thread {
            while (running) {
                Thread.sleep(5000)
                if (fails.get() >= 5 && System.currentTimeMillis() - ok.get() > 30_000) {
                    problem("no answers for 30s — resting 5 minutes")
                    getSharedPreferences("dns_vpn", MODE_PRIVATE).edit { putLong("rest_until", System.currentTimeMillis() + 5 * 60_000) }
                    runCatching {
                        getSystemService(DevicePolicyManager::class.java).setAlwaysOnVpnPackage(DeviceOwner.admin(this), null, false)
                    }
                    com.myassistant.app.update.Reporter.report(this, "فلتر الـ DNS وقف 5 دقايق", "no DNS answers for 30s; resting, then back on by itself")
                    DnsRetryWorker.after(this, 5 * 60_000L + 5_000L)
                    stopAll()
                    break
                }
            }
        }.apply { isDaemon = true; start() }
    }

    private fun problem(msg: String) {
        getSharedPreferences("dns_vpn", MODE_PRIVATE).edit { putString("problem", "${java.util.Date()}: $msg") }
    }

    private fun stopAll() {
        running = false
        runCatching { tun?.close() }
        tun = null
        workers.close()
        stopSelf()
    }

    override fun onRevoke() { stopAll(); super.onRevoke() }
    override fun onDestroy() { stopAll(); super.onDestroy() }
}

/**
 * The filter's threads. Android keeps the same service object between a stop and the next start while it's the
 * always-on VPN, so each start needs new threads: the old ones were gone for good, and no question got an answer.
 */
internal class Workers(private val size: Int) {
    private var pool: ExecutorService? = null

    @Synchronized fun open(): ExecutorService {
        close()
        return Executors.newFixedThreadPool(size).also { pool = it }
    }

    @Synchronized fun close() {
        pool?.shutdownNow()
        pool = null
    }
}

/** Puts the DNS filter back once its rest is over and the internet is back (it never stays off). */
class DnsRetryWorker(ctx: Context, params: androidx.work.WorkerParameters) : androidx.work.CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val r = DnsFilterVpn.ensure(applicationContext)
        return if (r == "resting after a failure") Result.retry() else Result.success()
    }

    companion object {
        fun after(ctx: Context, delayMs: Long) {
            val req = androidx.work.OneTimeWorkRequestBuilder<DnsRetryWorker>()
                .setInitialDelay(delayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
                .setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR, 1, java.util.concurrent.TimeUnit.MINUTES)
                .build()
            androidx.work.WorkManager.getInstance(ctx).enqueueUniqueWork("dns_retry", androidx.work.ExistingWorkPolicy.REPLACE, req)
        }
    }
}
