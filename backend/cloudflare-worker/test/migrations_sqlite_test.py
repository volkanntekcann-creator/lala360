from pathlib import Path
import sqlite3

ROOT = Path(__file__).resolve().parents[1]
MIGRATIONS = ROOT / "migrations"


def main() -> None:
    db = sqlite3.connect(":memory:")
    for name in (
        "0001_create_memories.sql",
        "0002_create_auth_sessions.sql",
        "0003_upgrade_legacy_memories.sql",
        "0004_memory_deletions.sql",
    ):
        db.executescript((MIGRATIONS / name).read_text(encoding="utf-8"))

    columns = {row[1] for row in db.execute("PRAGMA table_info(memory_deletions)")}
    assert columns == {"user_id", "memory_id", "deleted_at"}

    memory_id = "550e8400-e29b-41d4-a716-446655440000"
    db.execute(
        "INSERT INTO memories (user_id, id, content, type, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)",
        ("user-a", memory_id, "A secret note", "manual", "2026-12-26T00:00:00Z", "2026-12-26T00:00:00Z"),
    )

    with db:
        db.execute(
            "INSERT INTO memory_deletions (user_id, memory_id, deleted_at) VALUES (?, ?, ?) "
            "ON CONFLICT(user_id, memory_id) DO NOTHING",
            ("user-a", memory_id, "2026-12-26T00:01:00Z"),
        )
        db.execute("DELETE FROM memories WHERE user_id = ? AND id = ?", ("user-a", memory_id))

    # Repeating the delete is idempotent and does not replace the original timestamp.
    original = db.execute(
        "SELECT deleted_at FROM memory_deletions WHERE user_id = ? AND memory_id = ?",
        ("user-a", memory_id),
    ).fetchone()[0]
    with db:
        db.execute(
            "INSERT INTO memory_deletions (user_id, memory_id, deleted_at) VALUES (?, ?, ?) "
            "ON CONFLICT(user_id, memory_id) DO NOTHING",
            ("user-a", memory_id, "2026-12-26T00:02:00Z"),
        )
        db.execute("DELETE FROM memories WHERE user_id = ? AND id = ?", ("user-a", memory_id))
    assert db.execute(
        "SELECT deleted_at FROM memory_deletions WHERE user_id = ? AND memory_id = ?",
        ("user-a", memory_id),
    ).fetchone()[0] == original

    # A tombstoned UUID cannot be recreated for the same account.
    db.execute(
        "INSERT INTO memories (user_id, id, content, type, created_at, updated_at) "
        "SELECT ?, ?, ?, ?, ?, ? WHERE NOT EXISTS "
        "(SELECT 1 FROM memory_deletions WHERE user_id = ? AND memory_id = ?) "
        "ON CONFLICT(user_id, id) DO NOTHING",
        ("user-a", memory_id, "resurrection", "manual", "now", "now", "user-a", memory_id),
    )
    assert db.execute(
        "SELECT COUNT(*) FROM memories WHERE user_id = ? AND id = ?", ("user-a", memory_id)
    ).fetchone()[0] == 0

    # Tombstones are account-scoped: another account may use the same UUID.
    db.execute(
        "INSERT INTO memories (user_id, id, content, type, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)",
        ("user-b", memory_id, "B's note", "manual", "now", "now"),
    )
    assert db.execute(
        "SELECT COUNT(*) FROM memories WHERE user_id = ? AND id = ?", ("user-b", memory_id)
    ).fetchone()[0] == 1

    # The ledger contains no memory text.
    assert "A secret note" not in str(db.execute("SELECT * FROM memory_deletions").fetchall())
    print("D1 migration and deletion-ledger SQLite compatibility checks passed.")


if __name__ == "__main__":
    main()
