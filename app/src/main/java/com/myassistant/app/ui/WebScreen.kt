package com.myassistant.app.ui

import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.myassistant.app.web.HiddenBrowser

/**
 * "/web": shows Nova's background browser so the user can see the page or sign in to a site
 * themselves (passwords are typed by the user here, never by Nova). Sign-ins stay for later.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val web = remember { HiddenBrowser.view(ctx) }
    var address by remember { mutableStateOf(vm.webUrl ?: web.url.orEmpty()) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun go(raw: String) {
        val t = raw.trim()
        if (t.isEmpty()) return
        // Words without a dot = search on Google.
        val url = when {
            t.startsWith("http") -> t
            '.' in t && ' ' !in t -> "https://$t"
            else -> "https://www.google.com/search?q=" + android.net.Uri.encode(t)
        }
        if (HiddenBrowser.isBlocked(ctx, url)) { notice = "الموقع ده محظور من /extension"; return }
        notice = null
        web.loadUrl(url)
    }

    LaunchedEffect(vm.webUrl) {
        val asked = vm.webUrl
        when {
            asked != null -> { address = asked; go(asked); vm.webUrl = null }
            // Nothing open yet: start at Google instead of a blank page.
            web.url.isNullOrBlank() || web.url == "about:blank" -> { address = "google.com"; go("https://www.google.com") }
            else -> address = web.url.orEmpty()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            (web.parent as? ViewGroup)?.removeView(web)
            // Back to off-screen size for background use.
            web.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY))
            web.layout(0, 0, 1080, 2200)
        }
    }

    // Chrome-style bar: back · rounded address pill (lock + site, full address while editing) · reload,
    // with a thin loading line under it. Always left-to-right like a real browser.
    var editing by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    var current by remember { mutableStateOf(web.url.orEmpty()) }
    var progress by remember { mutableStateOf(100) }
    var canBack by remember { mutableStateOf(false) }
    // Phone's back gesture goes back a page first, like Chrome; on the first page it leaves.
    androidx.activity.compose.BackHandler(enabled = canBack) { web.goBack() }
    LaunchedEffect(Unit) {
        while (true) {
            current = web.url.orEmpty()
            progress = web.progress
            canBack = web.canGoBack()
            kotlinx.coroutines.delay(300)
        }
    }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val host = remember(current) { runCatching { android.net.Uri.parse(current).host?.removePrefix("www.") }.getOrNull() ?: current }
    val secure = current.startsWith("https://")

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding().navigationBarsPadding().imePadding()) {
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Ltr,
            androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    if (editing) { editing = false; focus.clearFocus() }
                    else if (web.canGoBack()) web.goBack() else vm.screen = Screen.Chat
                }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
                Row(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    if (!editing) {
                        Icon(
                            if (secure) Icons.Filled.Lock else Icons.Filled.Info, null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        value = if (editing) field else androidx.compose.ui.text.input.TextFieldValue(host),
                        onValueChange = { field = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            textDirection = androidx.compose.ui.text.style.TextDirection.Ltr,
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { go(field.text); editing = false; focus.clearFocus() }),
                        decorationBox = { inner ->
                            Box(contentAlignment = androidx.compose.ui.Alignment.CenterStart) {
                                if (editing && field.text.isEmpty()) {
                                    Text("ابحث أو اكتب عنوان", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                                }
                                inner()
                            }
                        },
                        modifier = Modifier.weight(1f).onFocusChanged { f ->
                            if (f.isFocused && !editing) {
                                editing = true
                                // Show the full address, all selected, like Chrome.
                                field = androidx.compose.ui.text.input.TextFieldValue(current, androidx.compose.ui.text.TextRange(0, current.length))
                            } else if (!f.isFocused) editing = false
                        },
                    )
                    if (editing && field.text.isNotEmpty()) {
                        IconButton(onClick = { field = androidx.compose.ui.text.input.TextFieldValue("") }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Filled.Close, "امسح", modifier = Modifier.size(18.dp))
                        }
                    }
                }
                IconButton(onClick = { if (progress < 100) web.stopLoading() else web.reload() }) {
                    Icon(if (progress < 100) Icons.Filled.Close else Icons.Filled.Refresh, if (progress < 100) "وقف" else "تحديث")
                }
            }
        }
        if (progress < 100) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp),
            )
        } else Spacer(Modifier.height(2.dp))
            notice?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
            AndroidView(
                factory = {
                    (web.parent as? ViewGroup)?.removeView(web)
                    web.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    web.setBackgroundColor(android.graphics.Color.WHITE)
                    web.requestLayout()
                    web
                },
                modifier = Modifier.fillMaxSize(),
            )
    }
}
