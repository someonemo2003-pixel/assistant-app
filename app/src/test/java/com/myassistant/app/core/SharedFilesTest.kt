package com.myassistant.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedFilesTest {
    private val pkg = "com.myassistant.app"
    private fun file(path: String) = SharedFiles.isNovasOwn("file", null, path, pkg)
    private fun content(authority: String) = SharedFiles.isNovasOwn("content", authority, "/files/x", pkg)

    @Test fun novasPrivateFilesAreRefused() {
        assertTrue(file("/data/data/$pkg/shared_prefs/secrets.xml"))
        assertTrue(file("/data/user/0/$pkg/databases/chats.db"))
        assertTrue(file("/data/data/other/../$pkg/files/x"))
        assertTrue(file("/proc/self/root/data/data/$pkg/files/x"))
        assertTrue(SharedFiles.isNovasOwn("FILE", null, "/data/data/$pkg/files/x", pkg))
    }

    @Test fun novasOwnProvidersAreRefused() {
        assertTrue(content("$pkg.files"))
        assertTrue(content("0@$pkg.files"))
        assertTrue(content("COM.myassistant.app.files"))
    }

    @Test fun ordinarySharesStillWork() {
        assertFalse(content("com.whatsapp.provider.media"))
        assertFalse(content("com.myassistant.apple.files"))
        assertFalse(content("media"))
        assertFalse(file("/storage/emulated/0/Download/report.pdf"))
        assertFalse(file("/storage/emulated/0/Download/Nova/$pkg.txt"))
    }
}
