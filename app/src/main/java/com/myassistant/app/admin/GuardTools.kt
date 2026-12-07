package com.myassistant.app.admin

import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.str
import org.json.JSONObject

class BlockAppTool : Tool {
    override val name = "block_app"
    override val title = "منع برنامج"
    override val description =
        "Block an app on this phone for good (removes it now if installed, covers its install button in the store, removes it " +
            "again if it gets installed). Blocking is permanent: there is no unblock and no allowing it for a while, not even for an hour — if they ask, say so kindly in one line and never look for another way. Give the app name as the user said it, and its Android package if you know it " +
            "(e.g. TikTok = com.zhiliaoapp.musically)."
    override val parameters = Schema.obj(
        "app" to Schema.string("App name, e.g. TikTok"),
        "package" to Schema.string("Optional Android package name if known"),
    )
    override suspend fun execute(args: JSONObject, ctx: ToolContext) =
        DeviceOwner.block(ctx.app, args.str("app"), args.str("package").ifBlank { null })
}

class AllowAppForTool : Tool {
    override val name = "allow_app_for"
    override val title = "سماح مؤقت لبرنامج"
    override val description =
        "Temporarily allow a BLOCKED app (e.g. Instagram for photos while travelling) for 1-24 hours. The block stays and " +
            "comes back by itself when the time ends (the app gets removed again). Use only when the user asks for it. If the user " +
            "gives no duration, ask how many hours. If it answers REFUSED (the user locked allowing), never look for another way to open the app."
    override val parameters = Schema.obj(
        "app" to Schema.string("App name as the user said it, e.g. انستا"),
        "hours" to Schema.string("Hours to allow, 1-24"),
        required = listOf("app", "hours"),
    )
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val h = args.str("hours").filter { it.isDigit() }.toIntOrNull() ?: return "How many hours? (1-24)"
        return DeviceOwner.allowFor(ctx.app, args.str("app"), h)
    }
}

class LockAllowancesTool : Tool {
    override val name = "lock_app_allowances"
    override val title = "قفل السماح المؤقت"
    override val description =
        "The user locks THEMSELVES out of temporarily allowing blocked apps (allow_app_for) for some days, e.g. to fight " +
            "phone addiction. Apps allowed right now get blocked again immediately. It can only be extended later: there is NO " +
            "way to undo or shorten it, so say that plainly before confirming. If the user gives no duration, ask how many days."
    override val parameters = Schema.obj(
        "days" to Schema.string("Days to lock, 1-365"),
        required = listOf("days"),
    )
    override val requiresConfirmation = true
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val d = args.str("days").filter { it.isDigit() }.toIntOrNull() ?: return "How many days? (1-365)"
        return DeviceOwner.lockAllowances(ctx.app, d)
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
            "\nTemporary allowing is LOCKED until " + java.text.SimpleDateFormat("EEEE d MMMM h:mm a", java.util.Locale("ar")).format(java.util.Date(it))
        }.orEmpty()
        return mode + lock + "\n" + (if (l.isEmpty()) "No blocked apps" else l.joinToString("\n") { "- ${it.name}" + (it.pkg?.let { p -> " ($p)" } ?: "") + (if (DeviceOwner.isAllowedNow(ctx.app, it)) " — allowed for now" else "") })
    }
}

class SuspendAppTool : Tool {
    override val name = "suspend_app"
    override val title = "إيقاف برنامج"
    override val description =
        "Pause an installed app so it can't be opened (stays installed), or resume it. Needs device-owner control."
    override val parameters = Schema.obj(
        "app" to Schema.string("App name or package"),
        "on" to Schema.string("'true' to pause, 'false' to resume"),
    )
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        if (!DeviceOwner.isOwner(ctx.app)) return "Device owner is OFF — tell the user to enable it from Settings → التحكم الكامل."
        val app = DeviceOwner.findInstalled(ctx.app, args.str("app")) ?: return "App not found"
        val on = args.str("on") != "false"
        return if (DeviceOwner.suspend(ctx.app, app.second, on)) (if (on) "${app.first} متوقف" else "${app.first} رجع يشتغل") else "Failed"
    }
}

class LockPhoneTool : Tool {
    override val name = "lock_phone"
    override val title = "قفل الشاشة"
    override val description = "Lock the screen now. Needs device-owner control."
    override val parameters = Schema.obj()
    override suspend fun execute(args: JSONObject, ctx: ToolContext) =
        if (DeviceOwner.lockNow(ctx.app)) "Locked" else "Can't lock — device owner is OFF"
}

class MuteNotificationsTool : Tool {
    override val name = "mute_notifications"
    override val title = "إشعارات برنامج"
    override val description =
        "Turn an app's notifications off or back on, in the background (no need to open Settings or the screen). " +
            "Use this instead of screen control for 'stop notifications from X'."
    override val parameters = Schema.obj(
        "app" to Schema.string("App name or package"),
        "on" to Schema.string("'false' to mute (default), 'true' to allow again"),
        required = listOf("app"),
    )
    override val learnable = true

    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val app = DeviceOwner.findInstalled(ctx.app, args.str("app")) ?: return "App not found"
        val allow = args.str("on") == "true"
        val how = DeviceOwner.muteNotifications(ctx.app, app.second, mute = !allow)
        return (if (allow) "Notifications of ${app.first} are back on" else "Muted notifications of ${app.first}") +
            if (how == "system") " (system level)" else " (Nova removes them as they arrive)"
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

class AccountabilityPartnerTool : Tool {
    override val name = "weekly_report_partner"
    override val title = "الشخص اللي يوصله التقرير الأسبوعي"
    override val description =
        "A trusted person (the user's choice) gets a short weekly WhatsApp report about the phone's protection: on or not, " +
            "how many times strict mode started by itself, Telegram removals, Telegram shield unlinked — no details. " +
            "action=set with the contact's name as saved (they get a first message explaining it; a previous person is told), " +
            "action=remove (the person is told it stopped), action=status, action=preview (the text as it would go now). " +
            "Only when the user asks for it themselves."
    override val parameters = Schema.obj(
        "action" to Schema.string("set | remove | status | preview"),
        "name" to Schema.string("For set: the contact's name as saved in WhatsApp"),
    )
    override val requiresConfirmation = true
    override fun describe(args: JSONObject) = when (args.optString("action")) {
        "set" -> "تقرير الحماية الأسبوعي يروح لـ ${args.optString("name")} (هيوصله رسالة تعريف دلوقتي)"
        "remove" -> "وقف التقرير الأسبوعي (الشخص هيتبلغ)"
        else -> "التقرير الأسبوعي"
    }
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val app = ctx.app
        return when (args.str("action")) {
            "set" -> com.myassistant.app.focus.WeeklyReport.setPartner(app, args.str("name"))
            "remove" -> com.myassistant.app.focus.WeeklyReport.removePartner(app)
            "preview" -> com.myassistant.app.focus.WeeklyReport.text(app)
            else -> com.myassistant.app.focus.WeeklyReport.partner(app).ifBlank { "No partner set." }.let { "Partner: $it" }
        }
    }
}
