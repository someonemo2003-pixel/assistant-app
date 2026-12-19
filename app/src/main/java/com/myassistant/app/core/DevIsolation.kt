package com.myassistant.app.core

import com.myassistant.app.BuildConfig

/**
 * Keeps "Nova Dev" (the dev build, docs/NOVA-DEV.md) from fighting the real Nova on the same phone.
 *
 * In release and debug builds every check here allows everything and every value is the production one, so the real
 * Nova behaves exactly as before. In Nova Dev, integrations that share something phone-wide with the real Nova are off
 * unless they were opted in when building: `gradle :app:assembleDev -PnovaDevOptIns=browser,background`.
 */
object DevIsolation {
    enum class Feature(val key: String) {
        /** The Edge extension's local server (port 47613 in Nova; 47614 in Nova Dev when opted in). */
        BROWSER("browser"),
        /** The DNS filter VPN (Android runs one VPN at a time: Nova Dev's would replace Nova's). */
        VPN("vpn"),
        /** Automatic WhatsApp replies (both apps would answer the same message). */
        AUTO_REPLY("autoreply"),
        /** The Telegram shield (a second Telegram session on the same account). */
        TELEGRAM("telegram"),
        /** Scheduled jobs that act on the phone: prayer alarms and lock, strict mode, place tracking, reports,
         *  proactive notes, teacher, health, accessibility keep-on and browser policy. */
        BACKGROUND("background"),
    }

    /** Pure rule (unit-tested): production allows all; dev allows only what was opted in. */
    fun allowed(dev: Boolean, optIns: String, feature: Feature): Boolean =
        !dev || parse(optIns).let { "all" in it || feature.key in it }

    fun parse(optIns: String): Set<String> =
        optIns.split(',', ' ', ';').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    fun allowed(feature: Feature): Boolean = allowed(BuildConfig.DEV, BuildConfig.DEV_OPT_INS, feature)

    /** Edge bridge port: the extension's fixed 47613 for Nova, a different one for Nova Dev. */
    fun browserPort(dev: Boolean): Int = if (dev) 47614 else 47613
    val browserPort: Int get() = browserPort(BuildConfig.DEV)

    /** Shared Downloads folder Nova writes its files to; Nova Dev keeps to its own. */
    fun downloadsPath(dev: Boolean): String = if (dev) "Download/Nova Dev/" else "Download/Nova/"
    val downloadsPath: String get() = downloadsPath(BuildConfig.DEV)
}
