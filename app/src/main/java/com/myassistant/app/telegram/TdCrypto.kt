package com.myassistant.app.telegram

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.StatFs
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import com.myassistant.app.BuildConfig
import com.myassistant.app.telegram.TdCryptoPlan.AtStart
import com.myassistant.app.telegram.TdCryptoPlan.State
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.coroutines.resume

/**
 * SEC-04: encrypts the Telegram shield's TDLib database with a random key K, kept wrapped by a non-exportable Android
 * Keystore key (docs/SEC-04-TDLIB-ENCRYPTION.md). Migration is off unless the build sets TDLIB_ENCRYPT
 * (`-PnovaTdlibEncrypt=true`); once a database is encrypted it always opens with K, whatever the flag says.
 *
 * Owner decisions (design §8), as recommended there: after 3 rolled-back tries it stays unencrypted (no forced relink);
 * it migrates only while Nova is on screen or the phone charges; the file cache is left alone; and device transfer
 * excludes the database and this state (res/xml/data_extraction_rules.xml).
 */
object TdCrypto {
    private const val PREFS = "tdlib_crypto"
    private const val ALIAS = "nova_tdlib_wrap_v1"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val STEP_TIMEOUT = 60_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun dbDir(ctx: Context) = File(ctx.filesDir, "tdlib")
    private fun backupDir(ctx: Context) = File(ctx.filesDir, "tdlib.plain-backup")
    private fun blobFile(ctx: Context) = File(ctx.noBackupFilesDir, "tdlib_key.v1")

    fun state(ctx: Context): State = State.of(prefs(ctx).getString("state", null))
    private fun setState(ctx: Context, s: State, vararg extra: Pair<String, Any>) {
        val e = prefs(ctx).edit().putString("state", s.key)
        for ((k, v) in extra) when (v) {
            is String -> e.putString(k, v)
            is Int -> e.putInt(k, v)
            is Long -> e.putLong(k, v)
        }
        e.commit() // not apply(): the order of state writes is what makes an interruption recoverable
    }
    private fun note(ctx: Context, error: String) { prefs(ctx).edit(commit = true) { putString("last_error", error) } }

    // ---------- the wrapped key ----------

    private fun wrapKey(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        if (!create) return null
        fun spec(strongBox: Boolean) = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .apply { if (strongBox && android.os.Build.VERSION.SDK_INT >= 28) setIsStrongBoxBacked(true) }
            .build()
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        return runCatching { gen.init(spec(true)); gen.generateKey() }
            .getOrElse { gen.init(spec(false)); gen.generateKey() } // no StrongBox on this phone: the TEE
    }

    private fun aad(ctx: Context) = TdKeyBlob.aad(ctx.packageName)

    /** K from the stored blob, or null when the blob or the Keystore key is gone or doesn't open. */
    private fun loadKey(ctx: Context): ByteArray? = runCatching {
        val wrap = wrapKey(create = false) ?: return null
        TdKeyBlob.open(wrap, blobFile(ctx).readBytes(), aad(ctx))
    }.getOrNull()

    private fun dropKey(ctx: Context) {
        blobFile(ctx).delete()
        runCatching { KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(ALIAS) }
    }

    // ---------- before every start ----------

    /**
     * Runs before TDLib starts (TDLib must not be running): finishes or undoes an interrupted migration and returns the
     * key to open the database with (empty = not encrypted).
     */
    fun beforeStart(ctx: Context): ByteArray {
        cleanOldLost(ctx)
        return when (TdCryptoPlan.atStart(state(ctx), backupDir(ctx).exists(), blobFile(ctx).exists())) {
            AtStart.PLAIN -> ByteArray(0)
            AtStart.DROP_STALE_BACKUP -> { backupDir(ctx).deleteRecursively(); ByteArray(0) }
            AtStart.ROLL_BACK -> { rollBack(ctx, "interrupted"); ByteArray(0) }
            AtStart.ENCRYPTED, AtStart.TRY_KEY -> loadKey(ctx)?.also {
                if (state(ctx) == State.MIGRATING) setState(ctx, State.ENCRYPTED) // TDLib refusing it (401) → markLost
            } ?: run { lose(ctx, "key_unavailable"); ByteArray(0) }
            AtStart.LOST -> { lose(ctx, prefs(ctx).getString("last_error", null) ?: "lost"); ByteArray(0) }
        }
    }

    /** TDLib refused K (401): the next start moves the database aside and starts fresh. */
    fun markLost(ctx: Context) = setState(ctx, State.LOST, "last_error" to "key_rejected")

    /** §5.3: the database can't be opened any more. Keep it aside for 7 days, drop the key, start plain and unlinked. */
    private fun lose(ctx: Context, why: String) {
        val db = dbDir(ctx)
        if (db.exists()) db.renameTo(File(ctx.filesDir, "tdlib.lost-${System.currentTimeMillis()}"))
        dropKey(ctx)
        setState(ctx, State.PLAIN, "last_error" to why, "lost_at" to System.currentTimeMillis())
        runCatching {
            com.myassistant.app.update.Reporter.report(ctx, "حماية تليجرام محتاجة تتربط تاني",
                "TDLib database key unavailable ($why); database set aside, relink needed.")
        }
    }

    private fun cleanOldLost(ctx: Context) {
        val weekAgo = System.currentTimeMillis() - 7 * 24 * 3_600_000L
        ctx.filesDir.listFiles { f -> f.name.startsWith("tdlib.lost-") }?.forEach { f ->
            val t = f.name.removePrefix("tdlib.lost-").toLongOrNull() ?: 0L
            if (t < weekAgo) f.deleteRecursively()
        }
    }

    private fun rollBack(ctx: Context, why: String) {
        val db = dbDir(ctx); val backup = backupDir(ctx)
        if (backup.exists()) {
            db.deleteRecursively()
            if (!backup.renameTo(db)) { backup.copyRecursively(db, overwrite = true); backup.deleteRecursively() }
        }
        dropKey(ctx)
        setState(ctx, State.PLAIN, "attempts" to attempts(ctx) + 1, "attempts_version" to BuildConfig.VERSION_CODE,
            "last_error" to why)
        runCatching {
            com.myassistant.app.update.Reporter.report(ctx, "تشفير تليجرام اترجع", "TDLib encryption migration rolled back: $why")
        }
    }

    // ---------- migration ----------

    private fun attempts(ctx: Context): Int {
        val p = prefs(ctx)
        return if (p.getInt("attempts_version", -1) == BuildConfig.VERSION_CODE) p.getInt("attempts", 0) else 0
    }

    private fun size(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf { size(it) } ?: 0L else f.length()

    private fun foregroundOrCharging(ctx: Context): Boolean {
        val me = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
        if (me.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return true
        return (ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager)?.isCharging == true
    }

    /** Null when a migration should run now, else the reason it doesn't (also recorded for diagnostics). */
    fun whyNotMigrate(ctx: Context, linked: Boolean): String? {
        val why = TdCryptoPlan.whyNotMigrate(
            enabled = BuildConfig.TDLIB_ENCRYPT, linked = linked, state = state(ctx), attemptsThisVersion = attempts(ctx),
            freeBytes = runCatching { StatFs(ctx.filesDir.path).availableBytes }.getOrDefault(0L),
            dbBytes = size(dbDir(ctx)), foregroundOrCharging = foregroundOrCharging(ctx),
        )
        if (why != null && why != "off" && !why.startsWith("state_")) prefs(ctx).edit { putString("skipped", why) }
        return why
    }

    /**
     * Design §4 steps 1–6, with TDLib not otherwise running in this process. Returns true when the database is now
     * encrypted; on any failure everything is rolled back and the shield starts plain as before.
     */
    suspend fun migrate(ctx: Context, params: (ByteArray) -> TdApi.SetTdlibParameters): Boolean {
        val k = ByteArray(32).also { SecureRandom().nextBytes(it) }
        // 1. Prepare: wrap K, write it durably, read it back.
        try {
            val wrap = wrapKey(create = true) ?: error("no keystore key")
            writeSynced(blobFile(ctx), TdKeyBlob.seal(wrap, k, aad(ctx)))
            check(loadKey(ctx)?.contentEquals(k) == true) { "key read-back differs" }
        } catch (e: Exception) {
            dropKey(ctx); note(ctx, "prepare: ${e.message}"); return false
        }
        // 2. Snapshot the plain database, then mark migrating.
        try {
            backupDir(ctx).deleteRecursively()
            copySynced(dbDir(ctx), backupDir(ctx))
        } catch (e: Exception) {
            backupDir(ctx).deleteRecursively(); dropKey(ctx); note(ctx, "snapshot: ${e.message}"); return false
        }
        setState(ctx, State.MIGRATING, "last_error" to "")
        var current: OneClient? = null
        return try {
            // 3–4. Open with the empty key, re-key to K, close.
            current = OneClient(params(ByteArray(0)))
            current.awaitReady()
            current.ok(TdApi.SetDatabaseEncryptionKey(k), "re-key")
            current.shutdown()
            // 5. Verify: K opens it and the session still works.
            current = OneClient(params(k))
            current.awaitReady()
            check(current.call(TdApi.GetMe()) is TdApi.User) { "getMe failed after re-key" }
            current.shutdown()
            current = null
            // 6. Commit, then drop the plain copy.
            setState(ctx, State.ENCRYPTED, "migrated_at" to System.currentTimeMillis(), "last_error" to "")
            backupDir(ctx).deleteRecursively()
            true
        } catch (e: Exception) {
            // TDLib must let go of the files before the plain copy is put back.
            runCatching { withTimeoutOrNull(STEP_TIMEOUT) { current?.shutdown() } }
            rollBack(ctx, e.message ?: e.javaClass.simpleName)
            false
        }
    }

    private fun writeSynced(f: File, bytes: ByteArray) {
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
        check(tmp.renameTo(f)) { "rename failed" }
    }

    private fun copySynced(from: File, to: File) {
        if (from.isDirectory) {
            to.mkdirs()
            from.listFiles()?.forEach { copySynced(it, File(to, it.name)) }
        } else {
            FileInputStream(from).use { i -> FileOutputStream(to).use { o -> i.copyTo(o); o.fd.sync() } }
        }
    }

    /** A short-lived TDLib client used only by the migration, separate from the shield's own client. */
    private class OneClient(private val params: TdApi.SetTdlibParameters) {
        private val states = Channel<TdApi.AuthorizationState>(Channel.UNLIMITED)
        private val client: Client = Client.create({ o ->
            if (o is TdApi.UpdateAuthorizationState) states.trySend(o.authorizationState)
        }, null, null)
        private var closeSent = false
        private var closed = false

        suspend fun call(f: TdApi.Function<*>): TdApi.Object = withTimeout(STEP_TIMEOUT) {
            suspendCancellableCoroutine { cont -> client.send(f) { r -> if (cont.isActive) cont.resume(r) } }
        }

        suspend fun ok(f: TdApi.Function<*>, what: String) {
            val r = call(f)
            if (r is TdApi.Error) error("$what: ${r.code} ${r.message}")
        }

        /** Sends the parameters when asked and waits for a signed-in session; anything else is a failure. */
        suspend fun awaitReady() = withTimeout(STEP_TIMEOUT) {
            while (true) {
                when (val s = states.receive()) {
                    is TdApi.AuthorizationStateWaitTdlibParameters -> ok(params, "parameters")
                    is TdApi.AuthorizationStateReady -> return@withTimeout
                    is TdApi.AuthorizationStateClosed -> { closed = true; error("closed before ready") }
                    is TdApi.AuthorizationStateLoggingOut, is TdApi.AuthorizationStateClosing,
                    is TdApi.AuthorizationStateWaitPhoneNumber, is TdApi.AuthorizationStateWaitCode,
                    is TdApi.AuthorizationStateWaitPassword, is TdApi.AuthorizationStateWaitOtherDeviceConfirmation ->
                        error("not signed in (${s.javaClass.simpleName})")
                    else -> {}
                }
            }
        }

        /** Closes TDLib and waits until it has released its files. */
        suspend fun shutdown() {
            if (closed) return
            if (!closeSent) { closeSent = true; client.send(TdApi.Close()) { } }
            withTimeout(STEP_TIMEOUT) { while (states.receive() !is TdApi.AuthorizationStateClosed) { } }
            closed = true
        }
    }

    fun statusJson(ctx: Context): JSONObject {
        val p = prefs(ctx)
        return JSONObject()
            .put("enabledInBuild", BuildConfig.TDLIB_ENCRYPT)
            .put("state", state(ctx).key)
            .put("attempts", attempts(ctx))
            .put("lastError", p.getString("last_error", "") ?: "")
            .put("skipped", p.getString("skipped", "") ?: "")
            .put("migratedAt", p.getLong("migrated_at", 0L))
    }
}
