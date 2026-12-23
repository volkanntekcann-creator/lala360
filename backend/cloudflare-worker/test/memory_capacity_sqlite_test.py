#!/usr/bin/env python3
"""Synthetic SQLite checks for the exact 100-row listing and 500-row indexing SQL limits."""
import sqlite3

def setup():
    db = sqlite3.connect(":memory:")
    db.executescript("""
      CREATE TABLE memories (
        id TEXT NOT NULL, user_id TEXT NOT NULL, content TEXT NOT NULL,
        type TEXT NOT NULL, created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
        PRIMARY KEY(user_id, id)
      );
      CREATE TABLE memory_deletions (
        user_id TEXT NOT NULL, memory_id TEXT NOT NULL, deleted_at TEXT NOT NULL,
        PRIMARY KEY(user_id, memory_id)
      );
      CREATE TABLE memory_vector_sync (
        user_id TEXT NOT NULL, memory_id TEXT NOT NULL, content_hash TEXT NOT NULL,
        embedding_model TEXT NOT NULL, tenant_key TEXT NOT NULL, updated_at TEXT NOT NULL,
        PRIMARY KEY(user_id, memory_id)
      );
    """)
    return db

def seed(db, count):
    db.executemany(
      "INSERT INTO memories VALUES (?, ?, ?, ?, ?, ?)",
      [(f"m{i:05d}", "synthetic-user", f"note {i}", "manual",
        f"2026-01-01T00:00:{i:05d}Z", f"2026-01-01T00:00:{i:05d}Z")
       for i in range(1, count + 1)]
    )

def list_query(db):
    return db.execute("""
      SELECT m.id FROM memories m
      WHERE m.user_id = ? AND NOT EXISTS (
        SELECT 1 FROM memory_deletions d
        WHERE d.user_id = m.user_id AND d.memory_id = m.id
      )
      ORDER BY m.created_at DESC LIMIT 100
    """, ("synthetic-user",)).fetchall()

def index_query(db):
    return db.execute("""
      SELECT m.id FROM memories m
      WHERE m.user_id = ? AND NOT EXISTS (
        SELECT 1 FROM memory_deletions d
        WHERE d.user_id = m.user_id AND d.memory_id = m.id
      )
      ORDER BY m.updated_at DESC LIMIT 501
    """, ("synthetic-user",)).fetchall()

def main():
    for n, expected in [(99,99),(100,100),(101,100),(500,100)]:
        db = setup(); seed(db,n)
        listed = list_query(db)
        assert len(listed) == expected, (n, len(listed))
        assert listed[0][0] == f"m{n:05d}"
        if n > 100: assert f"m{n-100:05d}" not in {r[0] for r in listed}
    db = setup(); seed(db, 501)
    indexed = index_query(db)
    assert len(indexed) == 501
    assert indexed[0][0] == "m00501" and indexed[-1][0] == "m00001"
    db.execute("INSERT INTO memory_deletions VALUES (?, ?, ?)", ("synthetic-user","m00501","2027-01-01"))
    db.execute("DELETE FROM memories WHERE user_id = ? AND id = ?", ("synthetic-user","m00501"))
    listed = list_query(db)
    assert len(listed) == 100 and listed[0][0] == "m00500"
    assert "m00401" in {r[0] for r in listed}
    print("SQLite synthetic capacity checks passed: index query 501-row fetch; list 99/100/101/500; tombstone refill.")

if __name__ == "__main__":
    main()
