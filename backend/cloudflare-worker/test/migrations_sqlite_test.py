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
    db.execute("PRAGMA foreign_keys = ON")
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

    apply(db, "0006_add_memory_updated_index.sql")
    index = db.execute(
        "SELECT sql FROM sqlite_master WHERE type = 'index' AND name = ?",
        ("idx_memories_user_updated",),
    ).fetchone()
    assert index and "user_id, updated_at DESC" in index[0], index

    apply(db, "0007_memory_vector_cleanup.sql")
    columns = {
        row[1]: row[2]
        for row in db.execute("PRAGMA table_info(memory_vector_cleanup)").fetchall()
    }
    expected_columns = {
        "id", "user_id", "memory_id", "vector_id", "status", "attempts",
        "next_attempt_at", "lease_until", "lease_token", "last_error_code", "created_at", "completed_at",
    }
    assert expected_columns.issubset(columns), sorted(columns)
    assert columns["user_id"] == "TEXT" and columns["memory_id"] == "TEXT"
    assert columns["vector_id"] == "TEXT"
    unique_indexes = db.execute(
        "PRAGMA index_list(memory_vector_cleanup)"
    ).fetchall()
    unique_columns = [
        tuple(row[2] for row in db.execute(f"PRAGMA index_info('{item[1]}')").fetchall())
        for item in unique_indexes if item[2]
    ]
    assert ("user_id", "memory_id") in unique_columns, unique_columns
    due_index = db.execute(
        "SELECT sql FROM sqlite_master WHERE type = 'index' AND name = ?",
        ("idx_memory_vector_cleanup_due",),
    ).fetchone()
    assert due_index and "status, next_attempt_at, lease_until" in due_index[0], due_index

    # Validate the status CHECK constraint and queue's unique tenant/memory identity.
    for memory_id in ("deleted-memory-1", "deleted-memory-2"):
        db.execute(
            "INSERT INTO memory_deletions (user_id, memory_id, deleted_at) VALUES (?, ?, ?)",
            ("google:user-a", memory_id, "2026-01-05"),
        )
    db.execute(
        "INSERT INTO memory_vector_cleanup (user_id, memory_id, vector_id, next_attempt_at, created_at) VALUES (?, ?, ?, ?, ?)",
        ("google:user-a", "deleted-memory-1", "vector-a", "2026-01-06", "2026-01-06"),
    )
    try:
        db.execute(
            "INSERT INTO memory_vector_cleanup (user_id, memory_id, vector_id, next_attempt_at, created_at) VALUES (?, ?, ?, ?, ?)",
            ("google:user-a", "deleted-memory-1", "vector-a-duplicate", "2026-01-06", "2026-01-06"),
        )
    except sqlite3.IntegrityError:
        pass
    else:
        raise AssertionError("Cleanup queue did not enforce unique (user_id, memory_id)")
    try:
        db.execute(
            "INSERT INTO memory_vector_cleanup (user_id, memory_id, vector_id, status, next_attempt_at, created_at) VALUES (?, ?, ?, ?, ?, ?)",
            ("google:user-a", "deleted-memory-2", "vector-b", "unknown", "2026-01-06", "2026-01-06"),
        )
    except sqlite3.IntegrityError:
        pass
    else:
        raise AssertionError("Cleanup queue accepted an unsupported status")

    plan = db.execute(
        """
        EXPLAIN QUERY PLAN
        SELECT m.id, m.content, m.updated_at
        FROM memories m
        WHERE m.user_id = ?
          AND NOT EXISTS (
            SELECT 1 FROM memory_deletions d
            WHERE d.user_id = m.user_id AND d.memory_id = m.id
          )
        ORDER BY m.updated_at DESC
        LIMIT 501
        """,
        ("google:user-a",),
    ).fetchall()
    plan_details = " ".join(row[3] for row in plan)
    assert "idx_memories_user_updated" in plan_details, plan_details
    assert "USE TEMP B-TREE FOR ORDER BY" not in plan_details, plan_details

    apply(db, "0007_memory_vector_cleanup.sql")
    db.execute("INSERT INTO memory_vector_cleanup (user_id, memory_id, vector_id, status, next_attempt_at, created_at) VALUES (?, ?, ?, 'pending', ?, ?)", ("google:user-a", "memory-legacy-1", "vector-legacy-test", "2026-01-06", "2026-01-06"))
    assert db.execute("SELECT COUNT(*) FROM memory_vector_cleanup WHERE user_id = ? AND memory_id = ?", ("google:user-a", "memory-legacy-1")).fetchone()[0] == 1
    for statement, message in [
        ("INSERT INTO memory_vector_cleanup (user_id, memory_id, vector_id, status, next_attempt_at, created_at) VALUES ('google:user-b', 'memory-legacy-1', 'vector-b', 'pending', '2026-01-06', '2026-01-06')", "missing owner tombstone accepted"),
        ("INSERT INTO memory_vector_cleanup (user_id, memory_id, vector_id, status, next_attempt_at, created_at) VALUES ('google:user-a', 'memory-legacy-1', 'vector-invalid', 'invalid', '2026-01-06', '2026-01-06')", "invalid queue status accepted"),
        ("INSERT INTO memory_vector_cleanup (user_id, memory_id, vector_id, status, next_attempt_at, created_at) VALUES ('google:user-a', 'memory-legacy-1', 'vector-duplicate', 'pending', '2026-01-06', '2026-01-06')", "duplicate queue item accepted"),
    ]:
        try:
            db.execute(statement)
        except sqlite3.IntegrityError:
            pass
        else:
            raise AssertionError(message)
    assert db.execute("SELECT COUNT(*) FROM memory_vector_cleanup WHERE user_id = ? AND memory_id = ? AND status = 'pending' AND next_attempt_at <= ?", ("google:user-a", "memory-legacy-1", "2026-01-07")).fetchone()[0] == 1
    # A tombstone without a completed cleanup job must never be removed:
    # the 0007 ON DELETE CASCADE would otherwise erase the pending cleanup record.
    apply(db, "0008_server_memory_consent.sql")
    # Simulate an interrupted 0009 migration after its first trigger, then rerun
    # the full migration. IF NOT EXISTS must preserve the first trigger and add
    # the second without failing or weakening the guard.
    migration_0009 = (MIGRATIONS / "0009_guard_memory_tombstone_cleanup.sql").read_text(encoding="utf-8")
    first_trigger = migration_0009.split("-- Also prevent direct deletion", 1)[0]
    db.executescript(first_trigger)
    apply(db, "0009_guard_memory_tombstone_cleanup.sql")
    trigger_count = db.execute(
        "SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name IN (?, ?)",
        ("prevent_memory_tombstone_delete_before_vector_cleanup", "prevent_incomplete_memory_vector_cleanup_delete"),
    ).fetchone()[0]
    assert trigger_count == 2, trigger_count
    # Replaying the complete migration set must be idempotent.
    for migration in (
        "0007_memory_vector_cleanup.sql",
        "0008_server_memory_consent.sql",
        "0009_guard_memory_tombstone_cleanup.sql",
    ):
        apply(db, migration)
    try:
        db.execute("DELETE FROM memory_deletions WHERE user_id = ? AND memory_id = ?", ("google:user-a", "memory-legacy-1"))
    except sqlite3.IntegrityError:
        pass
    else:
        raise AssertionError("Pending cleanup tombstone was deleted and its queue could be cascaded away")
    assert db.execute("SELECT COUNT(*) FROM memory_vector_cleanup WHERE user_id = ? AND memory_id = ?", ("google:user-a", "memory-legacy-1")).fetchone()[0] == 1
    try:
        db.execute("DELETE FROM memory_vector_cleanup WHERE user_id = ? AND memory_id = ?", ("google:user-a", "memory-legacy-1"))
    except sqlite3.IntegrityError:
        pass
    else:
        raise AssertionError("Pending cleanup queue record was deleted directly")

    # A tombstone with no queue record is also retained; this protects legacy or
    # incomplete deletion records until an operator reconciles their vector state.
    db.execute("INSERT INTO memory_deletions (user_id, memory_id, deleted_at) VALUES (?, ?, ?)", ("google:user-a", "legacy-tombstone-no-queue", "2026-01-08"))
    try:
        db.execute("DELETE FROM memory_deletions WHERE user_id = ? AND memory_id = ?", ("google:user-a", "legacy-tombstone-no-queue"))
    except sqlite3.IntegrityError:
        pass
    else:
        raise AssertionError("Tombstone without a completed cleanup job was deleted")

    db.execute("UPDATE memory_vector_cleanup SET status = 'completed', completed_at = ? WHERE user_id = ? AND memory_id = ?", ("2026-01-09", "google:user-a", "memory-legacy-1"))
    db.execute("DELETE FROM memory_deletions WHERE user_id = ? AND memory_id = ?", ("google:user-a", "memory-legacy-1"))
    assert db.execute("SELECT COUNT(*) FROM memory_vector_cleanup WHERE user_id = ? AND memory_id = ?", ("google:user-a", "memory-legacy-1")).fetchone()[0] == 0
    # Migration 0008 is additive, user-scoped, default-off, and safe to reapply.
    apply(db, "0008_server_memory_consent.sql")
    consent_columns = {row[1]: row for row in db.execute("PRAGMA table_info(memory_consent)").fetchall()}
    assert {"user_id", "enabled", "consent_version", "updated_at"}.issubset(consent_columns)
    assert consent_columns["enabled"][4] == "0", consent_columns["enabled"]
    db.execute(
        "INSERT INTO memory_consent (user_id, consent_version, updated_at) VALUES (?, ?, ?)",
        ("google:user-a", "v1", "2026-01-08"),
    )
    assert db.execute("SELECT enabled FROM memory_consent WHERE user_id = ?", ("google:user-a",)).fetchone()[0] == 0
    try:
        db.execute(
            "INSERT INTO memory_consent (user_id, enabled, consent_version, updated_at) VALUES (?, ?, ?, ?)",
            ("google:user-b", 2, "v1", "2026-01-08"),
        )
    except sqlite3.IntegrityError:
        pass
    else:
        raise AssertionError("Memory consent accepted a non-boolean enabled value")
    db.execute(
        "INSERT INTO memory_consent_events (event_id, user_id, enabled, consent_version, source, created_at) VALUES (?, ?, ?, ?, ?, ?)",
        ("event-grant", "google:user-a", 1, "v1", "android_app", "2026-01-08"),
    )
    db.execute(
        "INSERT INTO memory_consent_events (event_id, user_id, enabled, consent_version, source, created_at) VALUES (?, ?, ?, ?, ?, ?)",
        ("event-revoke", "google:user-a", 0, "v1", "android_app", "2026-01-09"),
    )
    assert db.execute(
        "SELECT enabled FROM memory_consent_events WHERE user_id = ? ORDER BY created_at DESC LIMIT 1",
        ("google:user-a",),
    ).fetchone()[0] == 0
    consent_index = db.execute(
        "SELECT sql FROM sqlite_master WHERE type = 'index' AND name = ?",
        ("idx_memory_consent_events_user_created",),
    ).fetchone()
    assert consent_index and "user_id, created_at DESC" in consent_index[0], consent_index

    # Migration 0010 stores versioned vector IDs and orphan cleanup work
    # independently of tombstones, so a delayed upsert remains cleanable even
    # after the deletion ledger has passed retention.
    apply(db, "0010_versioned_vector_orphan_cleanup.sql")
    sync_columns = {row[1]: row[2] for row in db.execute("PRAGMA table_info(memory_vector_sync)").fetchall()}
    assert sync_columns.get("vector_id") == "TEXT", sync_columns
    assert db.execute(
        "SELECT vector_id FROM memory_vector_sync WHERE user_id = ? AND memory_id = ?",
        ("google:user-a", "memory-legacy-1"),
    ).fetchone()[0] is None, "legacy sync rows must remain identifiable for fallback cleanup"

    orphan_columns = {
        row[1] for row in db.execute("PRAGMA table_info(memory_vector_orphan_cleanup)").fetchall()
    }
    assert {
        "id", "user_id", "memory_id", "vector_id", "status", "attempts",
        "next_attempt_at", "lease_until", "lease_token", "last_error_code",
        "created_at", "completed_at",
    }.issubset(orphan_columns), orphan_columns
    db.execute(
        "INSERT INTO memory_vector_orphan_cleanup (user_id, memory_id, vector_id, next_attempt_at, created_at) VALUES (?, ?, ?, ?, ?)",
        ("google:user-a", "late-memory", "late-vector-v1", "2026-01-10", "2026-01-10"),
    )
    try:
        db.execute(
            "DELETE FROM memory_vector_orphan_cleanup WHERE vector_id = ?",
            ("late-vector-v1",),
        )
    except sqlite3.IntegrityError:
        pass
    else:
        raise AssertionError("An unfinished orphan vector cleanup job was deleted")
    db.execute(
        "UPDATE memory_vector_orphan_cleanup SET status = 'completed', completed_at = ? WHERE vector_id = ?",
        ("2026-01-11", "late-vector-v1"),
    )
    db.execute(
        "DELETE FROM memory_vector_orphan_cleanup WHERE vector_id = ?",
        ("late-vector-v1",),
    )
    assert db.execute(
        "SELECT COUNT(*) FROM memory_vector_orphan_cleanup WHERE vector_id = ?",
        ("late-vector-v1",),
    ).fetchone()[0] == 0

    print("SQLite migrations 0001-0010 and server consent schema verified.")

if __name__ == "__main__":
    main()
