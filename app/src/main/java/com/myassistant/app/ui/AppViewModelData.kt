package com.myassistant.app.ui

import android.app.Application
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The data page: reminders, saved places and the backup file (state lives in AppViewModel).

fun AppViewModel.loadReminders() {
    viewModelScope.launch {
        val ctx = getApplication<Application>()
        val (r, p) = withContext(Dispatchers.IO) {
            val st = com.myassistant.app.reminders.ReminderStore.get(ctx)
            st.all() to st.places()
        }
        reminders.clear(); reminders.addAll(r)
        places.clear(); places.addAll(p)
    }
}

fun AppViewModel.deleteReminder(r: com.myassistant.app.reminders.Reminder) {
    viewModelScope.launch {
        val ctx = getApplication<Application>()
        withContext(Dispatchers.IO) {
            com.myassistant.app.reminders.ReminderScheduler.cancel(ctx, r)
            com.myassistant.app.reminders.ReminderStore.get(ctx).delete(r.id)
        }
        reminders.removeAll { it.id == r.id }
    }
}

fun AppViewModel.deletePlace(name: String) {
    viewModelScope.launch {
        withContext(Dispatchers.IO) { com.myassistant.app.reminders.ReminderStore.get(getApplication()).deletePlace(name) }
        places.removeAll { it.name == name }
    }
}

fun AppViewModel.exportBackup(uri: android.net.Uri) {
    viewModelScope.launch {
        notice = try {
            val n = withContext(Dispatchers.IO) { com.myassistant.app.data.Backup.export(getApplication(), uri) }
            "اتحفظت النسخة الاحتياطية ($n ملف)"
        } catch (e: Exception) {
            "معرفتش أحفظ النسخة: ${e.message}"
        }
    }
}

/** Returns true if the app must restart. */
suspend fun AppViewModel.importBackup(uri: android.net.Uri): String = try {
    val n = withContext(Dispatchers.IO) { com.myassistant.app.data.Backup.restore(getApplication(), uri) }
    "OK:$n"
} catch (e: Exception) {
    "ERR:${e.message}"
}
