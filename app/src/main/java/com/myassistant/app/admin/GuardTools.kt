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
    override val title = "سماح جروب أو قناة في تليجرام"
    override val description =
        "Telegram closes every channel, group and bot unless its name is on this list (chats with people always work). Add a " +
            "group or channel the user needs (college group, work channel) by its exact name as Telegram shows it. New names " +
            "count after 24 hours (only names added in the first 2 hours of this feature count at once) — say that plainly. " +
            "Bots can't be allowed. Never suggest this as a way around the protection."
    override val parameters = Schema.obj(
        "name" to Schema.string("The group or channel name exactly as it shows in Telegram"),
        required = listOf("name"),
    )
    override suspend fun execute(args: JSONObject, ctx: ToolContext) =
        com.myassistant.app.control.TelegramGuard.allow(ctx.app, args.str("name"))
}

class TelegramAllowedTool : Tool {
    override val name = "telegram_allowed_chats"
    override val title = "المسموح في تليجرام"
    override val description = "List the Telegram groups/channels that may be opened (everything else but chats with people closes). " +
        "With remove=<name>, takes one off the list (always allowed, at once)."
    override val parameters = Schema.obj("remove" to Schema.string("Optional: a name to take off the list"))
    override suspend fun execute(args: JSONObject, ctx: ToolContext): String {
        val r = args.str("remove")
        if (r.isNotBlank()) com.myassistant.app.control.TelegramGuard.remove(ctx.app, r)
        return com.myassistant.app.control.TelegramGuard.listText(ctx.app)
    }
}
