#!/usr/bin/env python3
"""
How fast Nova's one chat opens and scrolls when it gets very long.

Builds chats.db's tables exactly as ChatStore.onCreate does, fills the one chat with N messages (default 100,000),
then times the same SQL the app runs:
  - opening the chat: the newest page (ChatStore.page with no cursor)
  - scrolling up: each older page by its (created_at, rowid) cursor
  - memory: ChatStore.since (messages after a time)
  - and, for comparison, reading the whole chat at once (what opening a chat used to do).

Usage: python3 scripts/one_chat_bench.py [N]
"""
import json
import os
import random
import sqlite3
import sys
import tempfile
import time
import uuid

N = int(sys.argv[1]) if len(sys.argv) > 1 else 100_000
PAGE = 100
COLS = "id, role, text, tool_calls, tool_call_id, tool_name, raw, provider, created_at"

path = os.path.join(tempfile.mkdtemp(), "chats.db")
db = sqlite3.connect(path)
db.execute("CREATE TABLE conversations (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, "
           "created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, extracted INTEGER NOT NULL DEFAULT 0)")
db.execute("CREATE TABLE messages (id TEXT PRIMARY KEY, conv_id INTEGER NOT NULL, role TEXT NOT NULL, "
           "text TEXT NOT NULL, tool_calls TEXT, tool_call_id TEXT, tool_name TEXT, raw TEXT, provider TEXT, "
           "created_at INTEGER NOT NULL)")
db.execute("CREATE INDEX messages_conv ON messages(conv_id, created_at)")

now = int(time.time() * 1000)
db.execute("INSERT INTO conversations (title, created_at, updated_at) VALUES ('نوفا', ?, ?)", (now, now))
conv = 1
# Some old chats from before (they stay in the database but aren't shown).
for i in range(50):
    db.execute("INSERT INTO conversations (title, created_at, updated_at) VALUES (?, ?, ?)", (f"قديمة {i}", now, now))

roles = ["USER", "ASSISTANT", "TOOL", "ASSISTANT"]
words = "ازيك يا نوفا فكرني بكرة الساعة تسعة ابعت رسالة لأحمد شوف الإيميل عامل ايه النهارده تمام".split()
t0 = time.time()
rows = []
start = now - N * 1000
for i in range(N):
    role = roles[i % 4]
    text = " ".join(random.choice(words) for _ in range(random.randint(4, 60)))
    rows.append((str(uuid.uuid4()), conv, role, text, None, None, "terminal" if role == "TOOL" else None,
                 json.dumps({}), "نوفا", start + i * 1000 + (0 if i % 7 else -1000)))  # some equal times, like fast tool steps
    # and some messages in the old chats, so the index has to skip them
    if i % 10 == 0:
        rows.append((str(uuid.uuid4()), 2 + i % 50, "USER", text, None, None, None, "{}", None, start + i * 1000))
db.executemany("INSERT INTO messages (id, conv_id, role, text, tool_calls, tool_call_id, tool_name, raw, provider, created_at) "
               "VALUES (?,?,?,?,?,?,?,?,?,?)", rows)
db.commit()
print(f"filled {N:,} messages in the one chat (+{N // 10:,} in old chats) in {time.time() - t0:.1f}s, "
      f"db {os.path.getsize(path) / 1e6:.0f} MB")
db.close()
db = sqlite3.connect(path)  # fresh connection, like opening the app


def page(before=None):
    """ChatStore.page: newest PAGE messages before the cursor, oldest first, plus the cursor for the page before."""
    if before is None:
        where, args = "conv_id = ?", (conv,)
    else:
        where, args = "conv_id = ? AND (created_at < ? OR (created_at = ? AND rowid < ?))", (conv, before[0], before[0], before[1])
    got = db.execute(f"SELECT {COLS}, rowid FROM messages WHERE {where} "
                     f"ORDER BY created_at DESC, rowid DESC LIMIT {PAGE + 1}", args).fetchall()
    more = len(got) > PAGE
    kept = got[:PAGE]
    return list(reversed(kept)), ((kept[-1][8], kept[-1][9]) if more and kept else None)


def ms(f):
    t = time.perf_counter()
    r = f()
    return r, (time.perf_counter() - t) * 1000


(first, cursor), open_ms = ms(page)
print(f"open chat (newest {PAGE}):        {open_ms:7.2f} ms")
print("plan:", " | ".join(r[3] for r in db.execute(
    f"EXPLAIN QUERY PLAN SELECT {COLS}, rowid FROM messages WHERE conv_id = ? AND (created_at < ? OR (created_at = ? AND rowid < ?)) "
    f"ORDER BY created_at DESC, rowid DESC LIMIT {PAGE + 1}", (conv, 0, 0, 0))))

seen = {r[0] for r in first}
times, pages = [], 1
while cursor is not None:
    (msgs, cursor), t = ms(lambda: page(cursor))
    times.append(t)
    pages += 1
    for r in msgs:
        assert r[0] not in seen, "a message came twice"
        seen.add(r[0])
assert len(seen) == N, f"paging lost messages: {len(seen)} of {N}"
times.sort()
print(f"scroll up, {pages - 1:,} older pages:  median {times[len(times) // 2]:.2f} ms, "
      f"slowest {times[-1]:.2f} ms (every message came exactly once)")

recent, t = ms(lambda: db.execute(
    f"SELECT {COLS} FROM messages WHERE conv_id = ? AND created_at > ? AND role != 'TOOL' "
    f"ORDER BY created_at, rowid LIMIT ?", (conv, now - 600_000, 400)).fetchall())
print(f"memory: messages of the last 10 min: {t:7.2f} ms ({len(recent)} messages)")

_, whole = ms(lambda: db.execute(f"SELECT {COLS} FROM messages WHERE conv_id = ? ORDER BY created_at, rowid", (conv,)).fetchall())
print(f"whole chat at once (old way):     {whole:7.2f} ms  (and {N:,} messages kept in memory and on screen)")
