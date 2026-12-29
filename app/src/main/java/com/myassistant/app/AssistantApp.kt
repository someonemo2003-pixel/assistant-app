package com.myassistant.app

import com.myassistant.app.update.reportTo
import android.app.Application
import android.content.Context
import com.myassistant.app.agent.Agent
import com.myassistant.app.agent.MemoryExtractor
import com.myassistant.app.ai.ProviderRouter
import com.myassistant.app.ai.ProviderStore
import com.myassistant.app.data.AppSettings
import com.myassistant.app.data.ChatStore
import com.myassistant.app.fast.ExperienceStore
import com.myassistant.app.memory.MemoryStore
import com.myassistant.app.memory.SqliteMemoryStore
import com.myassistant.app.security.SecretStore
import com.myassistant.app.semantic.MeaningModel
import com.myassistant.app.semantic.Recall
import com.myassistant.app.control.PhoneButtonTool
import com.myassistant.app.control.MissedMessagesTool
import com.myassistant.app.control.ReadNotificationsTool
import com.myassistant.app.control.ReplyNotificationTool
import com.myassistant.app.control.DoStepsTool
import com.myassistant.app.control.ReadScreenTool
import com.myassistant.app.control.RunRecipeTool
import com.myassistant.app.control.ScrollTool
import com.myassistant.app.control.TapTool
import com.myassistant.app.control.TypeTextTool
import com.myassistant.app.tools.AddEventTool
import com.myassistant.app.tools.FindContactTool
import com.myassistant.app.tools.ListAppsTool
import com.myassistant.app.tools.ListEventsTool
import com.myassistant.app.tools.ListFilesTool
import com.myassistant.app.tools.LocationTool
import com.myassistant.app.tools.OpenFileTool
import com.myassistant.app.tools.OpenSettingsTool
import com.myassistant.app.tools.OpenUrlTool
import com.myassistant.app.tools.ReadFileTool
import com.myassistant.app.tools.SearchFilesTool
import com.myassistant.app.tools.ScreenTimeTool
import com.myassistant.app.tools.OpenAppTool
import com.myassistant.app.tools.RememberTool
import com.myassistant.app.tools.SearchChatsTool
import com.myassistant.app.tools.SearchMemoryTool
import com.myassistant.app.tools.SetAlarmTool
import com.myassistant.app.tools.SetTimerTool
import com.myassistant.app.tools.TeachShortcutTool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.ToolRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AssistantApp : Application() {
    lateinit var graph: AppGraph
        private set

    // Installed as early as possible: library start-up code runs before onCreate.
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        CrashLog.install(base)
    }

    override fun onCreate() {
        super.onCreate()
        com.myassistant.app.ui.universe.UniverseSettings.load(this)
        // /fresh: wipe the chat, memory and logs before anything opens them.
        runCatching { com.myassistant.app.data.FreshStart.runIfAsked(this) }
        graph = AppGraph(this)
        graph.startBackground()
        runCatching { com.myassistant.app.control.BrowserBridge.start(this) }
    }
}

/** Wires everything together. New tools/providers plug in here. */
class AppGraph(context: Context) {
    /** For background work that should outlive a screen (e.g. memory extraction). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = AppSettings(context)
    val secrets = SecretStore(context)
    val providers = ProviderStore(context, secrets)

    init {
        // Migrate the provider catalog without overwriting a saved chat choice.
        runCatching {
            providers.applyDefaultsOnce()?.let { (_, action) ->
                action?.let { settings.setActionBrain(it) }
            }
        }
    }
    val memory: MemoryStore = SqliteMemoryStore(context)
    val chats = ChatStore(context)
    val experience = ExperienceStore(context)
    val mail = com.myassistant.app.mail.MailConfig(context, secrets)
    val meaning = MeaningModel(context)
    val recall = Recall(meaning, memory, chats, experience)

    /** Tools that do things on the phone. Add a new capability here. */
    private val actionTools = listOf(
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

    val tools = ToolRegistry(
        actionTools + listOf(
            RememberTool(),
            com.myassistant.app.tools.ForgetMemoryTool(),
            SearchMemoryTool(),
            SearchChatsTool(),
            TeachShortcutTool(actionTools.filter { it.learnable && it.name != "run_recipe" }.associate { it.name to it.description }),
        ),
    ).also { it.hidden = com.myassistant.app.tools.ToolUsage.hidden(context.applicationContext) }

    val toolContext = ToolContext(context.applicationContext, memory, experience, recall, settings).also { it.mail = mail }
    val router = ProviderRouter(health = providers.health) { providers.activeProviders() }

    /** Modules ("قطع"): small signed add-ons that update without a new APK. */
    val modules = com.myassistant.app.modules.ModuleHost(context.applicationContext, tools, toolContext, router, settings)
    val moduleUpdater = com.myassistant.app.modules.ModuleUpdater(context.applicationContext, modules)

    /** The manager in front of the big brains: kind of request → model → related tools. */
    val dispatcher = com.myassistant.app.agent.Dispatcher(context.applicationContext, meaning)

    val agent = Agent(
        router = router,
        tools = tools,
        memory = memory,
        toolContext = toolContext,
        learnFromAi = { settings.learnFromAi.value },
        modules = modules,
        dispatcher = dispatcher,
    )

    val memoryExtractor = MemoryExtractor(router, memory)

    /** Loads the meaning model (if downloaded) and indexes anything new. */
    private val appContext = context.applicationContext

    fun startBackground() {
        // Expense tracking was removed: its saved data goes too (the database and its settings).
        runCatching {
            appContext.deleteDatabase("expenses.db")
            appContext.deleteSharedPreferences("expenses")
        }
        runCatching { com.myassistant.app.update.Reporter.prune(appContext) }
        runCatching { com.myassistant.app.focus.WeeklyReport.schedule(appContext); com.myassistant.app.focus.WeeklyReport.roll(appContext) }
        if (com.myassistant.app.telegram.TgShield.linked(appContext)) runCatching {
            com.myassistant.app.telegram.TgShield.start(appContext)
            com.myassistant.app.telegram.TgShieldWorker.schedule(appContext)
        }
        runCatching { com.myassistant.app.admin.DeviceOwner.watchInstalls(appContext) }
        runCatching { com.myassistant.app.admin.BankPause.recover(appContext) }.reportTo(appContext, "رجوع الحماية بعد البنك فشل")
        runCatching { com.myassistant.app.admin.BankPause.keepOn(appContext) }.reportTo(appContext, "تشغيل خدمة الوصول فشل")
        runCatching { com.myassistant.app.admin.BrowserPolicy.apply(appContext) }
        runCatching { com.myassistant.app.mail.NovaReport.schedule(appContext) }
        runCatching { com.myassistant.app.admin.DeviceOwner.seedDefaults(appContext) }
        runCatching { com.myassistant.app.admin.DeviceOwner.protectSelf(appContext); com.myassistant.app.admin.DeviceOwner.enforce(appContext) }
        runCatching { com.myassistant.app.focus.Focus.apply(appContext) }
        runCatching { com.myassistant.app.places.PlaceTracker.start(appContext) }
        runCatching { com.myassistant.app.prayer.Prayers.scheduleNext(appContext) }
        runCatching { com.myassistant.app.focus.StrictMode.scheduleNext(appContext) }
        runCatching { com.myassistant.app.streaks.Streaks.schedule(appContext) }
        // Browser rules (no InPrivate, no new profiles) and only Edge Canary, every time Nova starts.
        com.myassistant.app.core.Background.run(appContext, "تطبيق قواعد الموبايل عند التشغيل") {
            runCatching { com.myassistant.app.admin.BrowserPolicy.apply(appContext) }.onFailure { com.myassistant.app.update.Reporter.report(appContext, "قواعد المتصفح ما اتطبقتش", it) }
            com.myassistant.app.admin.DeviceOwner.enforce(appContext)
        }
        runCatching { com.myassistant.app.teacher.Teacher.schedule(appContext) }
        runCatching { modules.reload() }
        runCatching { com.myassistant.app.modules.ModuleUpdater.schedule(appContext) }
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            modules.list.collect { l -> if (l.isNotEmpty()) com.myassistant.app.library.LibraryGate.let { it.showShare(appContext, it.open(l)) } }
        }
        appScope.launch {
            runCatching { moduleUpdater.check() }
            dispatcher.warm(tools.everything)
        }
        runCatching { com.myassistant.app.proactive.Proactive.schedule(appContext) }
        runCatching { com.myassistant.app.update.Updater.schedule(appContext) }
        runCatching { com.myassistant.app.update.AppUpdates.schedule(appContext) }
        runCatching { com.myassistant.app.health.Health.schedule(appContext) }
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.myassistant.app.reminders.ReminderScheduler.rescheduleAll(appContext) }
            runCatching { com.myassistant.app.cycles.CycleReminders.refresh(appContext) }
        }
        appScope.launch {
            meaning.state.collect { if (meaning.isReady) dispatcher.warm(tools.everything) }
        }
        appScope.launch {
            meaning.warmUp()
            runCatching { recall.backfill() }
        }
    }

    /** Index new chats/memories/learned phrases soon after they're created. */
    fun indexSoon() {
        if (!meaning.isReady) return
        appScope.launch { runCatching { recall.backfill(300) } }
    }
}
