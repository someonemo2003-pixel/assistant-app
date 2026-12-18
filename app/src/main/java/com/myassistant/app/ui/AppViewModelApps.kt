package com.myassistant.app.ui

import android.app.Application
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

// The /blockapps page: the phone's apps, which are blocked, and their groups (state lives in AppViewModel).

fun AppViewModel.loadApps() {
    val ctx = getApplication<Application>()
    appsLoading = true
    viewModelScope.launch {
        appRows = withContext(Dispatchers.IO) {
            val DO = com.myassistant.app.admin.DeviceOwner
            val cats = com.myassistant.app.admin.AppCategories
            val pm = ctx.packageManager
            val browsers = DO.browserPackages(ctx)
            fun icon(pkg: String) = runCatching {
                pm.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
            val blocked = DO.blocked(ctx)
            val launcher = pm.queryIntentActivities(
                android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0,
            ).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }
                .filter { (p, _) ->
                    p != ctx.packageName && runCatching {
                        pm.getApplicationInfo(p, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0
                    }.getOrDefault(false)
                }
            val blockedRows = blocked.map { b ->
                val inst = b.pkg != null && launcher.any { it.first == b.pkg }
                AppViewModel.AppRow(b.name, b.pkg, cats.of(ctx, b.pkg, b.name, browsers), true, inst, b.pkg?.takeIf { inst }?.let(::icon))
            }
            val free = launcher.filter { (p, label) -> blocked.none { it.pkg == p || (it.pkg == null && it.name.equals(label, true)) } }
                .map { (p, label) -> AppViewModel.AppRow(label, p, cats.of(ctx, p, label, browsers), false, true, icon(p)) }
            (blockedRows + free).sortedBy { it.name.lowercase() }
        }
        appsLoading = false
    }
}

/** Blocks for good (there is no unblock), then refreshes the page. */
fun AppViewModel.blockApp(name: String, pkg: String?) {
    val ctx = getApplication<Application>()
    viewModelScope.launch {
        notice = withContext(Dispatchers.IO) { com.myassistant.app.admin.DeviceOwner.block(ctx, name, pkg) }
        loadApps()
    }
}

fun AppViewModel.moveApp(row: AppViewModel.AppRow, cat: com.myassistant.app.admin.AppCat) {
    com.myassistant.app.admin.AppCategories.move(getApplication(), row.pkg ?: row.name, cat)
    appRows = appRows.map { if (it === row) it.copy(cat = cat) else it }
}
