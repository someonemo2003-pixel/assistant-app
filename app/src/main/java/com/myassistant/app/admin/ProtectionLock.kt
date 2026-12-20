package com.myassistant.app.admin

import androidx.core.content.edit
import com.myassistant.app.update.reportTo
import android.content.Context
import android.os.Build
import android.provider.Settings
import org.json.JSONObject

/**
 * The user's "no way back" protection (they asked for it to be absolute): once on, it never turns off.
 * - A family DNS filter for the whole phone (every app and browser, even without the Edge extension), and the user
 *   can't change DNS or turn on a VPN (both would get around it).
 * - Edge Canary (with the Nova extension) is the only browser: Chrome and regular Edge are hidden.
 * - The screen service protects the extension inside Edge (see ScreenService.edgeGuard).
 * Needs device owner.
 */
object ProtectionLock {
    const val DNS_HOST = "family.cloudflare-dns.com"
    val OTHER_BROWSERS = listOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
        "com.microsoft.emmx", "com.microsoft.emmx.beta", "com.microsoft.emmx.dev",
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("protection_lock", Context.MODE_PRIVATE)

    fun isOn(ctx: Context) = prefs(ctx).getBoolean("on", false)

    /** Turns it on for good. */
    fun lock(ctx: Context): String {
        if (!DeviceOwner.isOwner(ctx)) return "Not possible: Nova isn't device owner on this phone, so it can't lock DNS."
        if (Build.VERSION.SDK_INT < 29) return "Not possible: needs Android 10 or newer."
        prefs(ctx).edit { putBoolean("on", true).putLong("since", System.currentTimeMillis()) }
        apply(ctx)
        return "Locked for good. Tell the user (Arabic): الحماية اتقفلت نهائي: فلتر DNS عائلي على الموبايل كله، ومينفعش تغيّر الـ DNS " +
            "ولا تشغّل VPN، وEdge Canary بقى المتصفح الوحيد (Chrome وEdge العادي اتخفوا)، وإضافة نوفا في Edge محمية."
    }

    /** Re-applies everything (called on every check, so changes made some other way get undone). */
    fun apply(ctx: Context) {
        if (!isOn(ctx) || !DeviceOwner.isOwner(ctx) || Build.VERSION.SDK_INT < 29) return
        val dpm = ctx.getSystemService(android.app.admin.DevicePolicyManager::class.java)
        val admin = DeviceOwner.admin(ctx)
        runCatching { dpm.addUserRestriction(admin, "disallow_config_private_dns") }
        runCatching { dpm.addUserRestriction(admin, "no_config_vpn") }
        OTHER_BROWSERS.forEach { pk -> runCatching { dpm.setApplicationHidden(admin, pk, true) } }
        // Setting DNS checks the server over the network: never on the main thread. The diagnosis showed it never took
        // (result -1 = it threw), so: read the real state from the device-owner API, lift the "no DNS changes" rule for
        // a moment while Nova sets it (the rule can block Nova too on some phones), keep the error, and retry later.
        // With other users on the phone (the Twin space) Android refuses the phone-wide DNS: the local DNS-filter VPN
        // does the same job then. Never both at once (with both, every lookup failed — no internet).
        runCatching { DnsFilterVpn.ensure(ctx) }.reportTo(ctx, "فلتر الـ DNS ما اشتغلش")
        val mode = runCatching { dpm.getGlobalPrivateDnsMode(admin) }.getOrDefault(-1)
        val host = runCatching { dpm.getGlobalPrivateDnsHost(admin) }.getOrNull()
        if (mode != android.app.admin.DevicePolicyManager.PRIVATE_DNS_MODE_PROVIDER_HOSTNAME || host != DNS_HOST) {
            com.myassistant.app.core.Background.run(ctx, "حماية الـ DNS") {
                var err = ""
                val r = runCatching {
                    runCatching { dpm.clearUserRestriction(admin, "disallow_config_private_dns") }
                    try { dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, DNS_HOST) }
                    finally { runCatching { dpm.addUserRestriction(admin, "disallow_config_private_dns") } }
                }.getOrElse { e -> err = "${e.javaClass.simpleName}: ${e.message}"; -1 }
                // Phone-wide DNS took: the VPN steps aside (both together break every lookup).
                if (r == android.app.admin.DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR) runCatching { DnsFilterVpn.stop(ctx) }
                prefs(ctx).edit { putInt("dns_result", r).putString("dns_error", err.take(300)).putLong("dns_at", System.currentTimeMillis()) }
                if (err.isNotEmpty()) com.myassistant.app.update.Reporter.report(ctx, "DNS الموبايل ما اتضبطش", err)
            }
        }
    }

    fun status(ctx: Context): JSONObject = JSONObject()
        .put("on", isOn(ctx))
        .put("since", prefs(ctx).getLong("since", 0))
        .put("deviceOwner", DeviceOwner.isOwner(ctx))
        // The device-owner getters exist from Android 10; older phones (and any failure) fall back to Settings.Global.
        .put("privateDnsMode", (if (Build.VERSION.SDK_INT >= 29) runCatching {
            val d = ctx.getSystemService(android.app.admin.DevicePolicyManager::class.java)
            when (d.getGlobalPrivateDnsMode(DeviceOwner.admin(ctx))) { 3 -> "hostname"; 2 -> "automatic"; 1 -> "off"; else -> "unknown" }
        }.getOrNull() else null) ?: (Settings.Global.getString(ctx.contentResolver, "private_dns_mode") ?: ""))
        .put("privateDnsHost", (if (Build.VERSION.SDK_INT >= 29) runCatching {
            ctx.getSystemService(android.app.admin.DevicePolicyManager::class.java).getGlobalPrivateDnsHost(DeviceOwner.admin(ctx))
        }.getOrNull() else null) ?: (Settings.Global.getString(ctx.contentResolver, "private_dns_specifier") ?: ""))
        .put("lastDnsResult", prefs(ctx).getInt("dns_result", -99))
        .put("dnsError", prefs(ctx).getString("dns_error", "") ?: "")
        .put("dnsTriedAt", prefs(ctx).getLong("dns_at", 0))
        .put("dnsVpn", DnsFilterVpn.status(ctx))
}

class LockProtectionTool : com.myassistant.app.tools.Tool {
    override val name = "lock_full_protection"
    override val title = "قفل الحماية نهائي"
    override val description =
        "The user's absolute, irreversible protection against porn and social media (they asked that it can never be undone): a " +
            "family DNS filter for the whole phone, no changing DNS, no VPN, Edge Canary (with the Nova extension) as the only " +
            "browser (Chrome and regular Edge get hidden), and the extension protected inside Edge. Before confirming, say plainly " +
            "that there is no way to turn it off and that VPN apps stop working. Never help weaken or get around it later."
    override val parameters = com.myassistant.app.tools.Schema.obj()
    override val requiresConfirmation = true
    override suspend fun execute(args: org.json.JSONObject, ctx: com.myassistant.app.tools.ToolContext): String =
        ProtectionLock.lock(ctx.app)
}

/**
 * Removes the phone's other users (Honor Parallel Space, App Twin's copies user): device owner may delete secondary
 * users even where adb is refused. Their data is deleted. With no other users left, Android also accepts the
 * phone-wide family DNS.
 */
class RemoveExtraUsersTool : com.myassistant.app.tools.Tool {
    override val name = "remove_extra_users"
    override val title = "امسح المساحات التانية"
    override val description = "Delete the phone's other users/spaces (Parallel Space, App Twin copies) and all their data, for good. " +
        "Use only when the user asks to remove Parallel Space / App Twin / the second space."
    override val parameters = com.myassistant.app.tools.Schema.obj()
    override val requiresConfirmation = true
    override fun describe(args: org.json.JSONObject) =
        "امسح المساحة الموازية ونسخ التطبيقات (App Twin) وكل بياناتها نهائي — مفيش رجوع"

    override suspend fun execute(args: org.json.JSONObject, ctx: com.myassistant.app.tools.ToolContext): String {
        val app = ctx.app
        if (!DeviceOwner.isOwner(app)) return "Error: Nova isn't the device owner."
        val dpm = app.getSystemService(android.app.admin.DevicePolicyManager::class.java)
        val admin = DeviceOwner.admin(app)
        if (android.os.Build.VERSION.SDK_INT < 28) return "Error: needs Android 9+."
        val users = runCatching { dpm.getSecondaryUsers(admin) }.getOrElse { return "Error: ${it.message}" }
        if (users.isEmpty()) return "مفيش مساحات تانية على الموبايل خلاص ✅"
        val um = app.getSystemService(android.os.UserManager::class.java)
        val done = mutableListOf<String>()
        val failed = mutableListOf<String>()
        for (u in users) {
            val id = runCatching { um.getSerialNumberForUser(u) }.getOrDefault(-1L)
            val ok = runCatching { dpm.removeUser(admin, u) }.getOrElse { e -> failed += "#$id (${e.message})"; null }
            if (ok == true) done += "#$id" else if (ok == false) failed += "#$id (الموبايل رفض)"
        }
        if (done.isNotEmpty()) runCatching { ProtectionLock.apply(app) } // the phone-wide DNS may be allowed now
        return buildString {
            if (done.isNotEmpty()) append("اتمسح: ${done.size} مساحة ✅. ")
            if (failed.isNotEmpty()) append("ماتمسحتش: ${failed.joinToString()} — Honor بيمنع ده، وفلتر الـVPN شغال بداله.")
        }
    }
}
