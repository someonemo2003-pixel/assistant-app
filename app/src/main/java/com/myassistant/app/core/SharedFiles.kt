package com.myassistant.app.core

import java.io.File

/**
 * Files shared to Nova by other apps. Nova opens them with its own rights, so an app could name one of Nova's private
 * files (keys, chats) and have Nova attach it. Those are refused; anything else is the sender's own business.
 */
object SharedFiles {
    /** True when the shared address points at Nova's own private storage or providers. */
    fun isNovasOwn(scheme: String?, authority: String?, path: String?, pkg: String): Boolean = when (scheme?.lowercase()) {
        // "10@authority" names another Android user's copy of the same provider.
        "content" -> authority.orEmpty().substringAfterLast('@').lowercase().let { it == pkg || it.startsWith("$pkg.") }
        "file", null -> {
            val asked = path.orEmpty()
            // The real path too: "..", links and /proc/self/root all lead back to the same folder.
            listOf(asked, runCatching { File(asked).canonicalPath }.getOrDefault(asked))
                .map { it.replace('\\', '/') }
                .any { p -> p.startsWith("/proc/") || (p.startsWith("/data/") && p.split('/').contains(pkg)) }
        }
        else -> false
    }
}
