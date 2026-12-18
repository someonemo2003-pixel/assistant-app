package com.myassistant.app.control

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.myassistant.app.AssistantApp
import com.myassistant.app.semantic.EmbedKind
import com.myassistant.app.semantic.Vectors
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors

/**
 * How the user really answers people: each message they send in a chat is paired with the message they were
 * answering, per chat, and kept on the phone only. The meaning model indexes the incoming side, so for a new
 * message Nova can find "times you answered something like this" — to reply in the user's own words (the same
 * reply when it's a routine one), or as examples for the big brain. Nova's own auto replies are never learned.
 */
class ReplyMemory private constructor(private val context: Context) :
    SQLiteOpenHelper(context, "reply_memory.db", null, 1) {

    data class Exchange(val chat: String, val incoming: String, val reply: String, val time: Long, val score: Float, val sameChat: Boolean)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE pairs (id INTEGER PRIMARY KEY AUTOINCREMENT, pkg TEXT NOT NULL, chat TEXT NOT NULL, " +
                "incoming TEXT NOT NULL, reply TEXT NOT NULL, time INTEGER NOT NULL, vec BLOB)",
        )
        db.execSQL("CREATE INDEX pairs_time ON pairs(time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private val io = Executors.newSingleThreadExecutor()

    /** Called for each message the user sent (seen in a chat notification). Background. */
    fun learn(mine: SavedNotification) {
        if (!mine.fromMe || mine.text.isBlank()) return
        io.execute { runCatching { learnNow(mine) } }
    }

    private fun learnNow(mine: SavedNotification) {
        // Nova's own replies show up as "mine" too: never learn from those.
        val recentAuto = AutoReply.log(context).filter { System.currentTimeMillis() - it.optLong("at") < 30 * 60_000L }
            .flatMap { it.optString("text").split('\n') }.map { it.trim() }
        if (mine.text.trim() in recentAuto) return

        val chat = AutoReply.norm(mine.conversation.ifBlank { mine.sender })
        val db = writableDatabase
        // Several short messages in a row = one answer.
        db.rawQuery("SELECT id, reply, time FROM pairs WHERE chat = ? ORDER BY time DESC LIMIT 1", arrayOf(chat)).use { c ->
            if (c.moveToFirst() && mine.time - c.getLong(2) in 0..120_000L) {
                db.update("pairs", ContentValues().apply { put("reply", (c.getString(1) + "\n" + mine.text).take(800)); put("time", mine.time) },
                    "id = ?", arrayOf(c.getLong(0).toString()))
                return
            }
        }
        val incoming = NotificationStore.get(context)
            .query(mine.time - 3 * 3_600_000L, onlyMessages = true, limit = 300, pkgs = listOf(mine.pkg))
            .filter { !it.fromMe && it.time <= mine.time && AutoReply.norm(it.conversation.ifBlank { it.sender }) == chat }
            .sortedBy { it.time }
        if (incoming.isEmpty()) return
        // The other person's last few lines before the user answered.
        val last = incoming.last().time
        val asked = incoming.filter { last - it.time < 5 * 60_000L }.takeLast(3).joinToString("\n") { it.text }.take(600)
        val id = db.insert("pairs", null, ContentValues().apply {
            put("pkg", mine.pkg); put("chat", chat); put("incoming", asked); put("reply", mine.text.take(800)); put("time", mine.time)
        })
        db.execSQL("DELETE FROM pairs WHERE id IN (SELECT id FROM pairs ORDER BY time DESC LIMIT -1 OFFSET 4000)")
        embed(id, asked)
    }

    private fun meaning() = runCatching { (context.applicationContext as AssistantApp).graph.meaning }.getOrNull()?.takeIf { it.isReady }

    private fun embed(id: Long, text: String) {
        val m = meaning() ?: return
        val v = runBlocking { withTimeoutOrNull(EMBED_MS) { m.embed(text, EmbedKind.SIMILARITY) } } ?: return
        writableDatabase.update("pairs", ContentValues().apply { put("vec", toBytes(v)) }, "id = ?", arrayOf(id.toString()))
    }

    /** Fills in vectors for pairs saved before the meaning model was ready. */
    private fun backfill(limit: Int = 200) {
        if (meaning() == null) return
        readableDatabase.rawQuery("SELECT id, incoming FROM pairs WHERE vec IS NULL ORDER BY time DESC LIMIT $limit", null).use { c ->
            while (c.moveToNext()) embed(c.getLong(0), c.getString(1))
        }
    }

    /**
     * Past answers to messages like [text], best first (same chat ranks higher). Uses the meaning model when it's
     * downloaded, word overlap otherwise. Blocking.
     */
    fun similar(chat: String, text: String, n: Int = 5): List<Exchange> {
        val target = AutoReply.norm(chat)
        val m = meaning()
        val q = m?.let { runBlocking { withTimeoutOrNull(EMBED_MS) { it.embed(text, EmbedKind.SIMILARITY) } } }
        if (q != null) io.execute { runCatching { backfill() } }
        val words = AutoReply.norm(text).split(' ').filter { it.length > 1 }.toSet()
        val rows = readableDatabase.rawQuery("SELECT chat, incoming, reply, time, vec FROM pairs ORDER BY time DESC LIMIT 3000", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val same = c.getString(0) == target
                    val vec = c.getBlob(4)
                    val base = if (q != null && vec != null) Vectors.dot(q, fromBytes(vec)) else {
                        val w = AutoReply.norm(c.getString(1)).split(' ').filter { it.length > 1 }.toSet()
                        if (words.isEmpty() || w.isEmpty()) 0f else (words intersect w).size.toFloat() / (words union w).size
                    }
                    add(Exchange(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), base + if (same) 0.05f else 0f, same))
                }
            }
        }
        return rows.sortedByDescending { it.score }.take(n.coerceIn(1, 12))
    }

    fun count(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM pairs", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun toJson(list: List<Exchange>): String = JSONArray(list.map {
        JSONObject().put("chat", it.chat).put("incoming", it.incoming).put("reply", it.reply)
            .put("time", it.time).put("score", it.score.toDouble()).put("sameChat", it.sameChat)
    }).toString()

    private fun toBytes(v: FloatArray): ByteArray =
        ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { v.forEach { putFloat(it) } }.array()

    private fun fromBytes(b: ByteArray): FloatArray {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(b.size / 4) { bb.getFloat() }
    }

    companion object {
        private const val EMBED_MS = 10_000L
        @Volatile private var instance: ReplyMemory? = null
        fun get(ctx: Context) = instance ?: synchronized(this) { instance ?: ReplyMemory(ctx.applicationContext).also { instance = it } }
    }
}
