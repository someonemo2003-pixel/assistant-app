package com.myassistant.app.telegram

import com.myassistant.app.telegram.TdCryptoPlan.AtStart
import com.myassistant.app.telegram.TdCryptoPlan.State
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.KeyGenerator

/** SEC-04: every start-up case of docs/SEC-04-TDLIB-ENCRYPTION.md §4–5, the migration gate, and the key blob. */
class TdCryptoPlanTest {
    @Test fun startCases() {
        // §5.1 table, row by row
        assertEquals(AtStart.ROLL_BACK, TdCryptoPlan.atStart(State.MIGRATING, backupExists = true, blobExists = true))
        assertEquals(AtStart.ROLL_BACK, TdCryptoPlan.atStart(State.MIGRATING, backupExists = true, blobExists = false))
        assertEquals(AtStart.TRY_KEY, TdCryptoPlan.atStart(State.MIGRATING, backupExists = false, blobExists = true))
        assertEquals(AtStart.LOST, TdCryptoPlan.atStart(State.MIGRATING, backupExists = false, blobExists = false))
        assertEquals(AtStart.ENCRYPTED, TdCryptoPlan.atStart(State.ENCRYPTED, backupExists = false, blobExists = true))
        assertEquals(AtStart.LOST, TdCryptoPlan.atStart(State.ENCRYPTED, backupExists = false, blobExists = false))
        assertEquals(AtStart.DROP_STALE_BACKUP, TdCryptoPlan.atStart(State.PLAIN, backupExists = true, blobExists = false))
        assertEquals(AtStart.PLAIN, TdCryptoPlan.atStart(State.PLAIN, backupExists = false, blobExists = false))
        assertEquals(AtStart.LOST, TdCryptoPlan.atStart(State.LOST, backupExists = false, blobExists = false))
    }

    @Test fun unknownOrMissingStateIsPlain() {
        assertEquals(State.PLAIN, State.of(null))
        assertEquals(State.PLAIN, State.of("garbage"))
        assertEquals(State.ENCRYPTED, State.of("encrypted"))
    }

    private fun why(
        enabled: Boolean = true, linked: Boolean = true, state: State = State.PLAIN, attempts: Int = 0,
        free: Long = 1L shl 30, db: Long = 5L shl 20, fgOrCharging: Boolean = true,
    ) = TdCryptoPlan.whyNotMigrate(enabled, linked, state, attempts, free, db, fgOrCharging)

    @Test fun migrationGate() {
        assertNull(why())
        assertEquals("off", why(enabled = false))
        assertEquals("state_encrypted", why(state = State.ENCRYPTED))
        assertEquals("state_migrating", why(state = State.MIGRATING))
        assertEquals("not_linked", why(linked = false))
        assertEquals("no_database", why(db = 0))
        assertEquals("too_many_attempts", why(attempts = TdCryptoPlan.MAX_ATTEMPTS))
        assertNull(why(attempts = TdCryptoPlan.MAX_ATTEMPTS - 1))
        assertEquals("background", why(fgOrCharging = false))
    }

    @Test fun spaceIsTwiceTheDatabasePlusMargin() {
        val db = 10L shl 20
        val need = 2 * db + TdCryptoPlan.SPACE_MARGIN
        assertEquals(need, TdCryptoPlan.spaceNeeded(db))
        assertNull(why(db = db, free = need))
        assertEquals("low_space", why(db = db, free = need - 1))
    }

    private fun aesKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun blobRoundTripsAndIsTamperProof() {
        val wrap = aesKey()
        val k = ByteArray(32) { it.toByte() }
        val aad = TdKeyBlob.aad("com.myassistant.app")
        val blob = TdKeyBlob.seal(wrap, k, aad)
        assertEquals(TdKeyBlob.VERSION, blob[0])
        assertArrayEquals(k, TdKeyBlob.open(wrap, blob, aad))

        // another app, a flipped bit, another wrapping key, another version, a truncated blob: all refused
        assertThrows(Exception::class.java) { TdKeyBlob.open(wrap, blob, TdKeyBlob.aad("com.myassistant.app.dev")) }
        assertThrows(Exception::class.java) { TdKeyBlob.open(wrap, blob.copyOf().also { it[20] = (it[20] + 1).toByte() }, aad) }
        assertThrows(Exception::class.java) { TdKeyBlob.open(aesKey(), blob, aad) }
        assertThrows(Exception::class.java) { TdKeyBlob.open(wrap, blob.copyOf().also { it[0] = 2 }, aad) }
        assertThrows(Exception::class.java) { TdKeyBlob.open(wrap, blob.copyOf(10), aad) }
    }

    @Test fun eachSealUsesAFreshIv() {
        val wrap = aesKey()
        val k = ByteArray(32) { 7 }
        val aad = TdKeyBlob.aad("p")
        val a = TdKeyBlob.seal(wrap, k, aad)
        val b = TdKeyBlob.seal(wrap, k, aad)
        assert(!a.copyOfRange(1, 13).contentEquals(b.copyOfRange(1, 13)))
    }
}
