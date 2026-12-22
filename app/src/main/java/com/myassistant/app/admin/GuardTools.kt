package com.myassistant.app.admin

import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.str
import org.json.JSONObject

class BlockAppTool : Tool {
    override val name = "block_app"
    override val title = "منع برنامج"
    override val requiresConfirmation = true
    override val description =
        "Block an app on this phone for good (removes it now if installed, covers its install button in the store, removes it " +
            "again if it gets installed). Blocking is permanent: there is no unblock and no allowing it for a while, not even for an hour — if they ask, say so kindly in one line and never look for another way. Give the app name as the user said it, and its Android package if you know it " +
            "(e.g. TikTok = com.zhiliaoapp.musically)."
    override val parameters = Schema.obj(
        "app" to Schema.string("App name, e.g. TikTok"),
        "package" to Schema.string("Optional Android package name if known"),
        required = listOf("app"),
    )
    override fun describe(args: JSONObject): String = buildString {
        append("منع برنامج ${args.str("app")} نهائيًا")
        append(" (الحزمة: ${args.str("package").ifBlank { "غير محددة" }})")
    }
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val app = args.str("app")
        if (app.isBlank()) return "Error: قولّي اسم البرنامج اللي عايز تمنعه."
        return DeviceOwner.block(ctx.app, app, args.str("package").ifBlank { null })
    }
}

class ListBlockedTool : Tool {
    override val name = "list_blocked_apps"
    override val title = "البرامج الممنوعة"
    override val description = "List blocked apps and whether full device-owner control is on."
    override val parameters = Schema.obj()
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val l = DeviceOwner.blocked(ctx.app)
        val mode = if (DeviceOwner.isOwner(ctx.app)) "Device owner: ON (full control)" else "Device owner: OFF (blocking via screen service only)"
        val lock = DeviceOwner.allowLockedUntil(ctx.app).takeIf { it > 0 }?.let {
            "\nTemporary allowing is LOCKED until " + java.text.SimpleDateFormat("EEEE d MMMM h:mm a", java.util.Locale.forLanguageTag("ar")).format(java.util.Date(it))
        }.orEmpty()
        return mode + lock + "\n" + (if (l.isEmpty()) "No blocked apps" else l.joinToString("\n") { "- ${it.name}" + (it.pkg?.let { p -> " ($p)" } ?: "") + (if (DeviceOwner.isAllowedNow(ctx.app, it)) " — allowed for now" else "") })
    }
}

class TelegramAllowTool : Tool {
    override val name = "telegram_allow_chat"
    override val title = "سماح بوت في تليجرام"
    override val description =
        "In Telegram, chats, groups and channels work (18+ ones close by themselves); bots close unless their name is on " +
            "this list. Add a bot the user needs (e.g. a college or delivery bot) by its exact name as Telegram shows it. New " +
            "names count after 24 hours (only names added in the first 2 hours of this feature count at once) — say that " +
            "plainly. Never suggest this as a way around the protection."
    override val parameters = Schema.obj(
        "name" to Schema.string("The bot's name exactly as it shows in Telegram"),
        required = listOf("name"),
    )
    override suspend fun execute(args: JSONObject, ctx: ToolContext) =
        com.myassistant.app.control.TelegramGuard.allow(ctx.app, args.str("name"))
}

class TelegramAllowedTool : Tool {
    override val name = "telegram_allowed_chats"
    override val title = "البوتات المسموحة في تليجرام"
    override val description = "List the Telegram bots that may be opened (other bots close; chats, groups and channels work unless 18+). " +
        "With remove=<name>, takes one off the list (always allowed, at once)."
    override val parameters = Schema.obj("remove" to Schema.string("Optional: a name to take off the list"))
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val r = args.str("remove")
        if (r.isNotBlank()) com.myassistant.app.control.TelegramGuard.remove(ctx.app, r)
        return com.myassistant.app.control.TelegramGuard.listText(ctx.app)
    }
}

class TelegramShieldTool : Tool {
    override val name = "telegram_shield"
    override val title = "حماية تليجرام"
    override val description =
        "Nova's Telegram shield (signed in to the user's Telegram account): keeps Telegram's 18+ filter on account-wide, leaves " +
            "18+ channels/groups, blocks 18+ bots, removes adult sticker packs, every hour. action=status shows it; action=run " +
            "sweeps now. If it isn't linked, tell the user to open ⚡ → 🛡️ حماية تليجرام (they type their own phone and code " +
            "there; never ask for the code or password in chat)."
    override val parameters = Schema.obj("action" to Schema.string("status or run"))
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val app = ctx.app
        if (!com.myassistant.app.telegram.TgShield.linked(app)) return "Not linked. The user opens ⚡ → 🛡️ حماية تليجرام to link it."
        if (args.str("action") == "run") return com.myassistant.app.telegram.TgShield.sweep(app) ?: "Telegram didn't come up; try again in a minute."
        return com.myassistant.app.telegram.TgShield.statusJson(app).toString()
    }
}

