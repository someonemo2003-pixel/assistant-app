package com.myassistant.app.focus

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/**
 * Nova's own little Quran player, so the strict mode can keep the recitation going without allowing a music app.
 * It plays the mp3s in a folder named Quran / قرآن / قران / مصحف (anywhere on the phone), in name order.
 */
object QuranPlayer {
    data class Track(val uri: Uri, val title: String, val folder: String)

    private val FOLDER = Regex("(quran|qur'an|koran|mushaf|قرآن|قران|القران|القرآن|مصحف)", RegexOption.IGNORE_CASE)

    var tracks by mutableStateOf<List<Track>>(emptyList())
        private set
    var index by mutableStateOf(-1)
        private set
    var playing by mutableStateOf(false)
        private set

    private var player: MediaPlayer? = null

    val current: Track? get() = tracks.getOrNull(index)

    /** Finds the Quran files (folder path or file name says Quran). */
    fun load(ctx: Context): List<Track> {
        val out = mutableListOf<Track>()
        val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.TITLE,
            if (android.os.Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.RELATIVE_PATH else MediaStore.Audio.Media.DATA)
        runCatching {
            ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, null, null, MediaStore.Audio.Media.DISPLAY_NAME)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1).orEmpty()
                    val path = c.getString(3).orEmpty()
                    if (!FOLDER.containsMatchIn(path) && !FOLDER.containsMatchIn(name)) continue
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
                    out += Track(uri, c.getString(2)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: name.substringBeforeLast('.'),
                        path.trimEnd('/').substringAfterLast('/'))
                }
            }
        }
        // Natural order: "2.mp3" before "10.mp3".
        tracks = out.sortedWith(compareBy({ it.folder }, { Regex("\\d+").find(it.title)?.value?.toIntOrNull() ?: Int.MAX_VALUE }, { it.title }))
        if (index >= tracks.size) index = -1
        return tracks
    }

    fun play(ctx: Context, i: Int = maxOf(index, 0)) {
        if (tracks.isEmpty()) load(ctx)
        // A file deleted since the list was read can't be opened (that used to close Nova): go on to the next one.
        firstThatOpens(i, tracks.size) { open(ctx, it) }
    }

    /** The first track from [from] on that [open]s, or null when none does. */
    internal fun firstThatOpens(from: Int, size: Int, open: (Int) -> Boolean): Int? = (from until size).firstOrNull(open)

    private fun open(ctx: Context, i: Int): Boolean {
        val t = tracks.getOrNull(i) ?: return false
        stop(keepIndex = true)
        index = i
        val p = MediaPlayer()
        player = p
        return runCatching { p.apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            setDataSource(ctx.applicationContext, t.uri)
            setOnCompletionListener { if (index + 1 < tracks.size) play(ctx, index + 1) else { this@QuranPlayer.playing = false } }
            setOnPreparedListener { start(); this@QuranPlayer.playing = true }
            prepareAsync()
        } }.onFailure { stop(keepIndex = true) }.isSuccess
    }

    fun toggle(ctx: Context) {
        val p = player
        when {
            p == null -> play(ctx)
            p.isPlaying -> { p.pause(); playing = false }
            else -> { p.start(); playing = true }
        }
    }

    // ---- Bluetooth headset (Quick Settings is off inside the lock, so Nova turns Bluetooth on itself) ----

    var headset by mutableStateOf<String?>(null)
        private set

    /** The Bluetooth headset audio goes to now, or null. */
    fun refreshHeadset(ctx: Context): String? {
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        val bt = am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET ||
                it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
        headset = bt?.productName?.toString()?.ifBlank { "سماعة بلوتوث" }
        return headset
    }

    fun bluetoothOn(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter?.isEnabled == true
    }.getOrDefault(false)

    /** Turns Bluetooth on (allowed for Nova as device owner); paired headsets connect by themselves. */
    @Suppress("DEPRECATION")
    fun turnOnBluetooth(ctx: Context): Boolean = runCatching {
        val a = ctx.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter ?: return false
        // Without BLUETOOTH_CONNECT (Android 12+) enable() throws, which used to end here as false anyway.
        a.isEnabled || (
            (Build.VERSION.SDK_INT < 31 ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) &&
                a.enable()
            )
    }.getOrDefault(false)

    fun next(ctx: Context) { if (tracks.isNotEmpty()) play(ctx, (index + 1) % tracks.size) }
    fun prev(ctx: Context) { if (tracks.isNotEmpty()) play(ctx, if (index <= 0) tracks.size - 1 else index - 1) }

    fun stop(keepIndex: Boolean = false) {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        playing = false
        if (!keepIndex) index = -1
    }
}
