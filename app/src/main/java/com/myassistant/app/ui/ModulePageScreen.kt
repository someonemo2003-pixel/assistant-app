package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*
import androidx.compose.foundation.background
import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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
    val c = Lunar.colors
    val scope = rememberCoroutineScope()
    // Module pages share Nova's night palette through these CSS variables.
    fun hex(x: Color) = String.format("#%06X", 0xFFFFFF and x.toArgb())
    val universe = Themes.universe
    val css = """
        <style>:root{--bg:${if (universe) "transparent" else hex(c.sky)};--surface:${if (universe) "#292d33df" else hex(c.panelHigh)};--text:${hex(c.text)};
        --muted:${hex(c.textMuted)};--primary:${hex(c.accent)};--on-primary:${hex(c.onLight)};--error:${hex(c.danger)};
        --line:${hex(c.line)};color-scheme:dark}</style>
        <script>window.__novaCbs={};window.__novaDone=function(k,r){var f=__novaCbs[k];delete __novaCbs[k];if(f)f(r);};
        window.novaCall=function(fn,args){return new Promise(function(res){var k='c'+Date.now()+Math.random();__novaCbs[k]=function(r){
        try{res(JSON.parse(r));}catch(e){res(r);}};NovaPage.callAsync(fn,JSON.stringify(args||{}),k);});};</script>
    """.trimIndent()

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().then(if (universe) Modifier else Modifier.background(c.sky))) {
        Column(Modifier.fillMaxSize()) {
            LunarTopBar(
                title = { Text(title, maxLines = 1) },
                navigationIcon = { LunarIconButton(onClick = { vm.screen = Screen.Chat }) { Icon(NovaIcons.Back, "رجوع") } },
            )
            if (html == null) {
                QuietWater("الصفحة دي مش موجودة. اتأكد إن القطعة متحدّثة وشغالة.")
                return@Column
            }
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(if (universe) android.graphics.Color.TRANSPARENT else c.sky.toArgb())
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
