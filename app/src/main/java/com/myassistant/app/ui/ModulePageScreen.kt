package com.myassistant.app.ui

import com.myassistant.app.ui.lunar.*
import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
    var page by remember { androidx.compose.runtime.mutableStateOf<WebView?>(null) }
    // A page with screens of its own (window.novaBack) goes back inside itself first.
    BackHandler {
        val web = page
        if (web == null) vm.screen = Screen.Chat
        else web.evaluateJavascript("!!(window.novaBack&&window.novaBack())") { if (it != "true") vm.screen = Screen.Chat }
    }
    val html = remember(id) { vm.modules.pageHtml(id) }
    val title = remember(id) { vm.modules.pageTitle(id) }
    val c = Lunar.colors
    val scope = rememberCoroutineScope()
    val res = androidx.compose.ui.platform.LocalContext.current.resources
    // Nova's own font, for pages that ask for "Nova Plex".
    val fonts = remember(id) {
        if (html?.contains("Nova Plex") != true) "" else listOf(400 to com.myassistant.app.R.font.plex_arabic_regular, 600 to com.myassistant.app.R.font.plex_arabic_semibold)
            .joinToString("") { (weight, font) ->
                val data = res.openRawResource(font).use { android.util.Base64.encodeToString(it.readBytes(), android.util.Base64.NO_WRAP) }
                "@font-face{font-family:'Nova Plex';font-weight:$weight;src:url(data:font/ttf;base64,$data)}"
            }
    }
    // A shared link, as JSON that can't close the script it sits in.
    val opened = remember(id, vm.pageLink) { vm.pageLink?.let { JSONObject().put("link", it).toString().replace("<", "\\u003c") } }
    // Shared again while the page is already open: it isn't loaded twice, it's told.
    androidx.compose.runtime.LaunchedEffect(opened) { if (opened != null) page?.evaluateJavascript("window.novaOpen&&window.novaOpen($opened)", null) }
    // Module pages share Nova's night palette through these CSS variables.
    fun hex(x: Color) = String.format("#%06X", 0xFFFFFF and x.toArgb())
    val css = remember(id) { """
        <style>:root{--bg:transparent;--surface:${hex(c.panelHigh)}df;--text:${hex(c.text)};
        --muted:${hex(c.textMuted)};--primary:${hex(c.accent)};--on-primary:${hex(c.onLight)};--error:${hex(c.danger)};
        --line:${hex(c.line)};color-scheme:dark}$fonts</style>
        <script>window.__novaOpen=${opened ?: "null"};window.__novaCbs={};window.__novaDone=function(k,r){var f=__novaCbs[k];delete __novaCbs[k];if(f)f(r);};
        window.novaCall=function(fn,args){return new Promise(function(res){var k='c'+Date.now()+Math.random();__novaCbs[k]=function(r){
        try{res(JSON.parse(r));}catch(e){res(r);}};NovaPage.callAsync(fn,JSON.stringify(args||{}),k);});};
        window.novaThumb=function(v){return new Promise(function(res){var k='t'+Date.now()+Math.random();__novaCbs[k]=res;NovaPage.thumbAsync(String(v),k);});};</script>
    """.trimIndent() }

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        // The keyboard shrinks the page instead of covering what is being typed.
        Column(Modifier.fillMaxSize().imePadding()) {
            LunarTopBar(
                title = { Text(title, maxLines = 1) },
                navigationIcon = { LunarIconButton(onClick = { vm.screen = Screen.Chat }) { Icon(NovaIcons.Back, "رجوع") } },
            )
            if (html == null) {
                QuietWater("الصفحة دي مش موجودة. اتأكد إن القطعة متحدّثة وشغالة.")
                return@Column
            }
            // Another module's page (a link shared while this one is open) is a new WebView, not this one with a new title.
            androidx.compose.runtime.key(id) { AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                WebView(ctx).apply {
                    // Without a fixed size, a page's vh units come out as zero.
                    layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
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

                        /** A video's picture: the page itself has no internet. */
                        @JavascriptInterface
                        fun thumbAsync(video: String, key: String) {
                            scope.launch {
                                val r = vm.modules.thumb(id, video)
                                web.evaluateJavascript("window.__novaDone(${JSONObject.quote(key)}, ${JSONObject.quote(r)})", null)
                            }
                        }
                    }, "NovaPage")
                    page = this
                    val doc = if (html.contains("<head>")) html.replaceFirst("<head>", "<head>$css") else css + html
                    loadDataWithBaseURL("https://module.nova/$id/", doc, "text/html", "utf-8", null)
                }
            }) }
        }
    }
}

private const val PAGE_CALL_MS = 30_000L
private const val TIMED_OUT = "{\"error\":\"timeout\"}"
