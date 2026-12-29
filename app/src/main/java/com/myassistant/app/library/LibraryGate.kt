package com.myassistant.app.library

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.myassistant.app.modules.ModuleHost

/** «مكتبتي» is a module: its code is in the app, and the installed, switched-on module is what opens it. */
object LibraryGate {
    const val MODULE = "library"
    const val SHARE = ".LibraryShare"

    fun open(list: List<ModuleHost.Info>) = list.any { it.manifest.id == MODULE && it.enabled && it.error == null }

    /** «احفظ في مكتبتي» is in Android's share list only while the module is on. */
    fun showShare(ctx: Context, on: Boolean) {
        val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        val name = ComponentName(ctx.packageName, "com.myassistant.app$SHARE")
        val pm = ctx.packageManager
        runCatching { if (pm.getComponentEnabledSetting(name) != want) pm.setComponentEnabledSetting(name, want, PackageManager.DONT_KILL_APP) }
    }
}
