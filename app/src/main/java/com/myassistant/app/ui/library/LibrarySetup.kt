package com.myassistant.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.myassistant.app.library.LibraryProblem

@Composable
internal fun LibrarySetup(state: LibraryUiState, actions: LibraryActions) {
    val lost = state.stage == LibraryStage.LOST
    Column(Modifier.widthIn(max = 510.dp).fillMaxSize().verticalScroll(rememberScrollState())
        .padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        if (state.stage == LibraryStage.LOADING) {
            LibraryBusy("بنفتح المكتبة…")
            return@Column
        }
        Icon(if (lost) NovaIcons.Folder else NovaIcons.Shelf, null, Modifier.size(54.dp), Lunar.colors.success)
        Text(if (lost) "اختار فولدر المكتبة تاني" else "فين تحب تحط مكتبتك؟", style = Lunar.type.display)
        Text(if (lost) problemText(LibraryProblem.NO_ACCESS)
             else "اختار فولدر على الموبايل. ملفاتك هتفضل فيه، وتقدر تفتحها وتعدّلها من مدير الملفات حتى لو شِلت نوفا.",
            style = Lunar.type.body, color = Lunar.colors.textMuted)
        LunarCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (lost) "آخر مكان" else "المكان المقترح", style = Lunar.type.label, color = Lunar.colors.success)
                Text(if (lost) state.place?.path.orEmpty().ifBlank { "فولدر المكتبة" } else "Documents/Nova/Library",
                    style = Lunar.type.headingSmall, literal = true)
                LibraryButton(if (lost) "اختار الفولدر تاني" else "استخدم المكان ده",
                    { actions.choosePlace(!lost) }, Modifier.fillMaxWidth(), NovaIcons.Folder)
                if (!lost) LibraryButton("اختار مكان تاني", { actions.choosePlace(false) }, Modifier.fillMaxWidth(),
                    kind = ButtonKind.Quiet)
                else LibraryButton("جرّب تاني", actions::refresh, Modifier.fillMaxWidth(), kind = ButtonKind.Quiet)
            }
        }
        Text("القراءة والبحث على الموبايل، من غير إنترنت.", style = Lunar.type.bodySmall, color = Lunar.colors.textMuted)
    }
}
