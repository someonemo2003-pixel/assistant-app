package com.myassistant.app.telegram

/**
 * SEC-04 decisions for encrypting the Telegram (TDLib) database, kept free of Android so every case in
 * docs/SEC-04-TDLIB-ENCRYPTION.md (sections 4 and 5) is covered by JVM tests. TdCrypto does the actual work.
 */
object TdCryptoPlan {
    enum class State(val key: String) {
        PLAIN("plain"), MIGRATING("migrating"), ENCRYPTED("encrypted"), LOST("lost");

        companion object {
            fun of(s: String?): State = entries.firstOrNull { it.key == s } ?: PLAIN
        }
    }

    /** What to do before TDLib starts, from the saved state and the files on disk. */
    enum class AtStart {
        /** Start with the empty key (today's behaviour). */
        PLAIN,
        /** Delete a stale plain backup left by an earlier rollback, then start plain. */
        DROP_STALE_BACKUP,
        /** Died during migration: restore the plain backup, then start plain. */
        ROLL_BACK,
        /** Start with the wrapped key K. */
        ENCRYPTED,
        /** Migrating, but the backup is gone: try K; TDLib refusing it (401) goes to [LOST]. */
        TRY_KEY,
        /** The key can't be used: move the database aside, drop the key and start fresh (the user relinks). */
        LOST,
    }

    fun atStart(state: State, backupExists: Boolean, blobExists: Boolean): AtStart = when (state) {
        State.PLAIN -> if (backupExists) AtStart.DROP_STALE_BACKUP else AtStart.PLAIN
        State.MIGRATING -> when {
            backupExists -> AtStart.ROLL_BACK
            blobExists -> AtStart.TRY_KEY
            else -> AtStart.LOST
        }
        State.ENCRYPTED -> if (blobExists) AtStart.ENCRYPTED else AtStart.LOST
        State.LOST -> AtStart.LOST
    }

    const val MAX_ATTEMPTS = 3
    const val SPACE_MARGIN = 20L * 1024 * 1024

    /** Free space needed: a full copy of the database for the backup, room for TDLib's re-key, and a margin. */
    fun spaceNeeded(dbBytes: Long): Long = 2 * dbBytes + SPACE_MARGIN

    /**
     * Whether to migrate now, or why not (null = go). Only a linked shield whose database is still plain, with enough
     * space, while the user is in the app or the phone is charging (a background start is easily killed), and not
     * after [MAX_ATTEMPTS] rolled-back tries in this app version.
     */
    fun whyNotMigrate(
        enabled: Boolean,
        linked: Boolean,
        state: State,
        attemptsThisVersion: Int,
        freeBytes: Long,
        dbBytes: Long,
        foregroundOrCharging: Boolean,
    ): String? = when {
        !enabled -> "off"
        state != State.PLAIN -> "state_${state.key}"
        !linked -> "not_linked"
        dbBytes <= 0 -> "no_database"
        attemptsThisVersion >= MAX_ATTEMPTS -> "too_many_attempts"
        freeBytes < spaceNeeded(dbBytes) -> "low_space"
        !foregroundOrCharging -> "background"
        else -> null
    }
}
