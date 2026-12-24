package com.myassistant.app.bench

import com.myassistant.app.control.*
import com.myassistant.app.tools.*

/** The same tools as `actionTools` in AppGraph (AssistantApp.kt). BenchToolsTest fails when the two differ. */
fun realActionTools(): List<Tool> = listOf(
    SetAlarmTool(), SetTimerTool(), OpenAppTool(),
    // screen control
    ReadScreenTool(), DoStepsTool(), TapTool(), TypeTextTool(), ScrollTool(), PhoneButtonTool(), RunRecipeTool(),
    // phone data
    com.myassistant.app.admin.BlockAppTool(), com.myassistant.app.admin.LockProtectionTool(), com.myassistant.app.control.EdgeUpdateExtensionTool(), com.myassistant.app.control.EdgeInstallCrxTool(), com.myassistant.app.control.EdgeTeachUpdateTool(),
    com.myassistant.app.tools.RoutineSaveTool(), com.myassistant.app.tools.RoutineListTool(), com.myassistant.app.tools.RoutineDeleteTool(),
    com.myassistant.app.tools.NovaDiagnosisTool(), com.myassistant.app.tools.TimeReportTool(),
    com.myassistant.app.tools.MakeFileTool(), com.myassistant.app.tools.ReadAttachmentTool(),
    com.myassistant.app.tools.ToolsReportTool(), com.myassistant.app.tools.ToolsPutAwayTool(),
    com.myassistant.app.admin.RemoveExtraUsersTool(), com.myassistant.app.admin.ListBlockedTool(),
    com.myassistant.app.admin.TelegramAllowTool(), com.myassistant.app.admin.TelegramAllowedTool(),
    com.myassistant.app.admin.TelegramShieldTool(),
    com.myassistant.app.terminal.TerminalTool(), com.myassistant.app.terminal.OpenCodePlanTool(), com.myassistant.app.terminal.OpenCodeDoTool(), com.myassistant.app.terminal.OpenCodeModelsTool(),
    com.myassistant.app.settings.AppStatusTool(), com.myassistant.app.settings.ChangeSettingTool(),
    com.myassistant.app.settings.CheckUpdateTool(), com.myassistant.app.settings.OpenSetupTool(),
    com.myassistant.app.teacher.TeacherReportTool(),
    com.myassistant.app.prayer.PrayedTool(), com.myassistant.app.prayer.PrayerLockPlacesTool(), com.myassistant.app.prayer.PrayerReportTool(),
    com.myassistant.app.prayer.LogHabitTool(), com.myassistant.app.prayer.HabitReportTool(),
    com.myassistant.app.streaks.StreakSetTool(), com.myassistant.app.streaks.StreakReportTool(), com.myassistant.app.streaks.StreakRemoveTool(), com.myassistant.app.reading.ReadingReportTool(),
    com.myassistant.app.cycles.CycleSaveTool(), com.myassistant.app.cycles.CycleMarkTool(), com.myassistant.app.cycles.CycleListTool(), com.myassistant.app.cycles.CycleDeleteTool(),
    com.myassistant.app.focus.FocusAddTool(), com.myassistant.app.focus.FocusListTool(), com.myassistant.app.focus.FocusRemoveTool(),
    ReadNotificationsTool(), MissedMessagesTool(), ReplyNotificationTool(), com.myassistant.app.control.AutoReplyTool(), com.myassistant.app.control.SendWhatsAppTool(),
    FindContactTool(),
    ListEventsTool(), AddEventTool(), LocationTool(),
    ListFilesTool(), SearchFilesTool(), ReadFileTool(), OpenFileTool(),
    // device
    com.myassistant.app.mail.ReportTool(), com.myassistant.app.mail.CheckEmailTool(), com.myassistant.app.mail.SearchEmailTool(), com.myassistant.app.mail.ReadEmailTool(),
    com.myassistant.app.mail.MarkEmailReadTool(), com.myassistant.app.mail.DraftEmailTool(), com.myassistant.app.mail.SendEmailTool(),
    // Nova's own browser is gone (the user's choice): every page opens in Edge Canary, where the protection is.
    com.myassistant.app.web.WebSearchTool(), com.myassistant.app.bridge.MediaFlowTool(),
    com.myassistant.app.gtasks.TasksListTool(), com.myassistant.app.tasks.TaskSaveTool(), com.myassistant.app.tasks.TaskDoneTool(), com.myassistant.app.tasks.TaskDeleteTool(),
    com.myassistant.app.reminders.AddReminderTool(), com.myassistant.app.reminders.ListRemindersTool(),
    com.myassistant.app.reminders.CancelReminderTool(), com.myassistant.app.reminders.SavePlaceTool(),
    com.myassistant.app.health.PlacesTool(),
    ScreenTimeTool(), OpenSettingsTool(), ListAppsTool(), OpenUrlTool(),
)
