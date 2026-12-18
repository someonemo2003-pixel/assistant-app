package com.myassistant.app.ui

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * A module's own page: its HTML, in a WebView with no internet, talking to the module through NovaPage.call(fn, json)
 * (only the module's page_* functions), or without waiting through novaCall(fn, args), which returns a Promise. The app's colors come in as CSS variables, so the page matches light/dark.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ModulePageScreen(vm: AppViewModel) {
    val id = vm.pageModuleId ?: run { vm.screen = Screen.Chat; return }
    BackHandler { vm.screen = Screen.Chat }
    val html = remember(id) { vm.modules.pageHtml(id) }
    val title = remember(id) { vm.modules.pageTitle(id) }
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val dark = isSystemInDarkTheme()
    fun hex(x: Color) = String.format("#%06X", 0xFFFFFF and x.toArgb())
    val css = """
        <style>:root{--bg:${hex(c.background)};--surface:${hex(c.surfaceContainerHigh)};--text:${hex(c.onBackground)};
        --muted:${hex(c.onSurfaceVariant)};--primary:${hex(c.primary)};--on-primary:${hex(c.onPrimary)};--error:${hex(c.error)};
        --line:${hex(c.outlineVariant)};color-scheme:${if (dark) "dark" else "light"}}</style>
        <script>window.__novaCbs={};window.__novaDone=function(k,r){var f=__novaCbs[k];delete __novaCbs[k];if(f)f(r);};
        window.novaCall=function(fn,args){return new Promise(function(res){var k='c'+Date.now()+Math.random();__novaCbs[k]=function(r){
        try{res(JSON.parse(r));}catch(e){res(r);}};NovaPage.callAsync(fn,JSON.stringify(args||{}),k);});};</script>
    """.trimIndent()

    Surface(Modifier.fillMaxSize(), color = c.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(onClick = { vm.screen = Screen.Chat }) { Text("رجوع") }
            }
            if (html == null) {
                Text("الصفحة دي مش موجودة. اتأكد إن القطعة متحدّثة وشغالة.", Modifier.padding(20.dp))
                return@Column
            }
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(c.background.toArgb())
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    webViewClient = object : WebViewClient() {
                        // The page can't go anywhere else.
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = true
                    }
                    val web = this
                    addJavascriptInterface(object {
                        // Old pages wait for the answer here (on the WebView's bridge thread, not the screen's), so it's capped.
                        @JavascriptInterface
                        fun call(fn: String, argsJson: String): String = runBlocking {
                            withTimeoutOrNull(PAGE_CALL_MS) { vm.modules.pageCall(id, fn, argsJson) } ?: TIMED_OUT
                        }

                        /** Nothing waits: the answer comes back to window.__novaDone(key, json) when it's ready. */
                        @JavascriptInterface
                        fun callAsync(fn: String, argsJson: String, key: String) {
                            scope.launch {
                                val r = withTimeoutOrNull(PAGE_CALL_MS) { vm.modules.pageCall(id, fn, argsJson) } ?: TIMED_OUT
                                web.evaluateJavascript("window.__novaDone(${JSONObject.quote(key)}, ${JSONObject.quote(r)})", null)
                            }
                        }
                    }, "NovaPage")
                    val doc = if (html.contains("<head>")) html.replaceFirst("<head>", "<head>$css") else css + html
                    loadDataWithBaseURL("https://module.nova/$id/", doc, "text/html", "utf-8", null)
                }
            })
        }
    }
}

private const val PAGE_CALL_MS = 30_000L
private const val TIMED_OUT = "{\"error\":\"timeout\"}"
