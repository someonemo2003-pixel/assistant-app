package com.myassistant.app.web

import com.myassistant.app.tools.Schema
import com.myassistant.app.tools.Tool
import com.myassistant.app.tools.ToolContext
import com.myassistant.app.tools.str
import org.json.JSONObject

private suspend fun safe(block: suspend () -> String): String = try {
    block()
} catch (e: Exception) {
    "Search error: ${e.message ?: e.javaClass.simpleName}"
}

class WebSearchTool : Tool {
    override val name = "web_search"
    override val readOnly = true
    override val title = "بحث على النت"
    override val description =
        "Search the web in the background (nothing opens on screen). Use for current facts, news, dates, prices, " +
            "'دوّر على …'. To read a result, open it in Edge Canary with edge_open and read it with edge_read_page (Nova has no browser of its own)."
    override val parameters = Schema.obj("query" to Schema.string("What to search for"), required = listOf("query"))
    override suspend fun execute(args: JSONObject, ctx: ToolContext) = safe { WebSearch.search(ctx.app, args.str("query")) }
}
