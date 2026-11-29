package com.myassistant.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.myassistant.app.web.Amo
import com.myassistant.app.web.HiddenBrowser
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoView

/**
 * "/web": Nova's browser (Firefox engine). Chrome-style bar, extensions button (uBlock Origin comes
 * installed; add any Firefox extension). Sign-ins made here are Nova's own; passwords are typed by the
 * user, never by Nova.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val st by HiddenBrowser.state.collectAsState()
    var notice by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue("")) }
    var showExt by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    fun go(raw: String) {
        val t = raw.trim()
        if (t.isEmpty()) return
        val url = when {
            t.startsWith("http") -> t
            '.' in t && ' ' !in t -> "https://$t"
            else -> "https://www.google.com/search?q=" + android.net.Uri.encode(t)
        }
        if (HiddenBrowser.isBlocked(ctx, url)) { notice = "الموقع ده محظور من /extension"; return }
        notice = null
        HiddenBrowser.loadUri(ctx, url)
    }

    LaunchedEffect(vm.webUrl) {
        val asked = vm.webUrl
        when {
            asked != null -> { go(asked); vm.webUrl = null }
            st.url.isBlank() || st.url == "about:blank" -> go("https://www.google.com")
        }
    }
    androidx.activity.compose.BackHandler(enabled = st.canGoBack) { HiddenBrowser.goBack(ctx) }

    val host = remember(st.url) { runCatching { android.net.Uri.parse(st.url).host?.removePrefix("www.") }.getOrNull() ?: st.url }
    val secure = st.url.startsWith("https://")
    val loading = st.progress < 100

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding().navigationBarsPadding().imePadding()) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    if (editing) { editing = false; focus.clearFocus() }
                    else if (st.canGoBack) HiddenBrowser.goBack(ctx) else vm.screen = Screen.Chat
                }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
                Row(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!editing) {
                        Icon(if (secure) Icons.Filled.Lock else Icons.Filled.Info, null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    BasicTextField(
                        value = if (editing) field else TextFieldValue(host),
                        onValueChange = { field = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface, textDirection = TextDirection.Ltr),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { go(field.text); editing = false; focus.clearFocus() }),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (editing && field.text.isEmpty()) Text("ابحث أو اكتب عنوان", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                inner()
                            }
                        },
                        modifier = Modifier.weight(1f).onFocusChanged { f ->
                            if (f.isFocused && !editing) { editing = true; field = TextFieldValue(st.url, TextRange(0, st.url.length)) }
                            else if (!f.isFocused) editing = false
                        },
                    )
                    if (editing && field.text.isNotEmpty()) {
                        IconButton(onClick = { field = TextFieldValue("") }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Filled.Close, "امسح", modifier = Modifier.size(18.dp))
                        }
                    }
                }
                IconButton(onClick = { if (loading) HiddenBrowser.stop(ctx) else HiddenBrowser.reload(ctx) }) {
                    Icon(if (loading) Icons.Filled.Close else Icons.Filled.Refresh, if (loading) "وقف" else "تحديث")
                }
                IconButton(onClick = { showExt = true }) { Icon(Icons.Filled.Extension, "الإضافات") }
            }
        }
        if (loading) LinearProgressIndicator(progress = { st.progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp))
        else Spacer(Modifier.height(2.dp))
        notice?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        AndroidView(
            factory = { c -> GeckoView(c).apply { setSession(HiddenBrowser.session(c)) } },
            onRelease = { v -> v.releaseSession() },
            modifier = Modifier.fillMaxSize(),
        )
    }

    if (showExt) {
        ModalBottomSheet(onDismissRequest = { showExt = false }) {
            ExtensionsSheet(onOpen = { url -> showExt = false; HiddenBrowser.loadUri(ctx, url) })
        }
    }
}

/** The user's extensions: on/off, settings, remove; search Firefox's store and add. */
@Composable
private fun ExtensionsSheet(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val installed = remember { mutableStateListOf<HiddenBrowser.Ext>() }
    val results = remember { mutableStateListOf<Amo.Addon>() }
    var query by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var removeAsk by remember { mutableStateOf<HiddenBrowser.Ext?>(null) }

    suspend fun refresh() {
        installed.clear()
        installed.addAll(runCatching { HiddenBrowser.extensions(ctx) }.getOrDefault(emptyList()))
    }
    LaunchedEffect(Unit) { refresh() }

    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("الإضافات", style = MaterialTheme.typography.titleLarge) }
        if (installed.isEmpty()) item { Text("مفيش إضافات لسه.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(installed, key = { "i-" + it.id }) { e ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    if (e.description.isNotBlank()) Text(e.description, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
                e.options?.takeIf { it.isNotBlank() }?.let { url ->
                    IconButton(onClick = { onOpen(url) }) { Icon(Icons.Filled.Settings, "إعدادات الإضافة") }
                }
                Switch(checked = e.enabled, onCheckedChange = { on ->
                    scope.launch { runCatching { HiddenBrowser.setEnabled(ctx, e, on) }; refresh() }
                })
                IconButton(onClick = { removeAsk = e }) { Icon(Icons.Filled.Delete, "شيل الإضافة") }
            }
        }
        item {
            Spacer(Modifier.height(8.dp))
            Text("أضف إضافة من متجر Firefox", style = MaterialTheme.typography.titleMedium)
        }
        item {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("اسم الإضافة، زي Dark Reader") }, shape = RoundedCornerShape(20.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    status = "بيدوّر…"
                    scope.launch {
                        results.clear()
                        runCatching { Amo.search(query) }.onSuccess { results.addAll(it); status = if (it.isEmpty()) "مفيش نتايج" else null }
                            .onFailure { status = "مفيش نت أو المتجر مش بيرد" }
                    }
                }),
            )
        }
        status?.let { s -> item { Text(s, style = MaterialTheme.typography.bodySmall) } }
        items(results, key = { "r-" + it.xpi }) { a ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(a.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    Text(a.summary, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = {
                    status = "بيضيف ${a.name}…"
                    scope.launch {
                        runCatching { HiddenBrowser.install(ctx, a.xpi) }
                            .onSuccess { status = "اتضافت ${it.name}" }
                            .onFailure { status = "ما اتضافتش: ${it.message ?: "خطأ"}" }
                        refresh()
                    }
                }) { Text("أضف") }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    removeAsk?.let { e ->
        AlertDialog(
            onDismissRequest = { removeAsk = null },
            title = { Text("تشيل ${e.name}؟") },
            confirmButton = { TextButton(onClick = {
                removeAsk = null
                scope.launch { runCatching { HiddenBrowser.uninstall(ctx, e) }; refresh() }
            }) { Text("شيلها", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { removeAsk = null }) { Text("لا") } },
        )
    }
}
