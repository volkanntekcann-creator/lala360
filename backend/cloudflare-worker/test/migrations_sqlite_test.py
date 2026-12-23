#!/usr/bin/env python3
"""Execute D1 migrations against SQLite to catch SQL and data-copy regressions.

This is a local compatibility test, not a substitute for inspecting the real remote D1
schema and migration history before applying migrations.
"""
from pathlib import Path
import sqlite3

ROOT = Path(__file__).resolve().parents[1]
MIGRATIONS = ROOT / "migrations"

def apply(db: sqlite3.Connection, filename: str) -> None:
    db.executescript((MIGRATIONS / filename).read_text(encoding="utf-8"))

def main() -> None:
    db = sqlite3.connect(":memory:")
    apply(db, "0001_create_memories.sql")
    db.execute(
        "INSERT INTO memories (id, user_id, content, type, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)",
        ("memory-legacy-1", "google:user-a", "legacy note", "manual", "2026-01-01", "2026-01-01"),
    )
    db.commit()
    for migration in ("0002_create_auth_sessions.sql", "0003_upgrade_legacy_memories.sql"):
        apply(db, migration)
    migrated = db.execute(
        "SELECT user_id, id, content, type FROM memories WHERE id = ?", ("memory-legacy-1",)
    ).fetchone()
    assert migrated == ("google:user-a", "memory-legacy-1", "legacy note", "manual"), migrated

    db.execute(
        "INSERT INTO memories (user_id, id, content, type, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)",
        ("google:user-b", "memory-legacy-1", "other user's note", "manual", "2026-01-02", "2026-01-02"),
    )
    try:
        db.execute(
            "INSERT INTO memories (user_id, id, content, type, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)",
            ("google:user-a", "memory-legacy-1", "duplicate", "manual", "2026-01-03", "2026-01-03"),
        )
    except sqlite3.IntegrityError:
        pass
    else:
        raise AssertionError("Composite primary key did not reject a duplicate user/memory identity")

    apply(db, "0004_memory_deletions.sql")
    db.execute(
        "INSERT INTO memory_deletions (user_id, memory_id, deleted_at) VALUES (?, ?, ?)",
        ("google:user-a", "memory-legacy-1", "2026-01-04"),
    )
    assert db.execute(
        "SELECT COUNT(*) FROM memory_deletions WHERE user_id = ? AND memory_id = ?",
        ("google:user-a", "memory-legacy-1"),
    ).fetchone()[0] == 1

    apply(db, "0005_create_memory_vector_sync.sql")
    db.execute(
        "INSERT INTO memory_vector_sync (user_id, memory_id, content_hash, embedding_model, tenant_key, updated_at) VALUES (?, ?, ?, ?, ?, ?)",
        ("google:user-a", "memory-legacy-1", "hash", "model", "tenant", "2026-01-05"),
    )
    assert db.execute("SELECT COUNT(*) FROM memory_vector_sync").fetchone()[0] == 1
    print("SQLite migration execution passed; legacy row preserved and composite identity verified.")

if __name__ == "__main__":
    main()
