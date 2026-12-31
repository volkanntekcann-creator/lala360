import test from "node:test";
import assert from "node:assert/strict";
import { createHmac } from "node:crypto";
import worker from "../src/v1.js";

const secret = "synthetic-mutation-test-secret-at-least-32-bytes";
const envBase = {
  LALA_SESSION_SECRET: secret,
  LALA_SESSION_ISSUER: "lala360-test",
  LALA_SESSION_AUDIENCE: "lala360-api"
};
const b64url = value => Buffer.from(typeof value === "string" ? value : JSON.stringify(value)).toString("base64url");
function token(userId = "synthetic-user") {
  const header = b64url({ alg: "HS256", typ: "JWT" });
  const payload = b64url({
    sub: userId, iss: envBase.LALA_SESSION_ISSUER, aud: envBase.LALA_SESSION_AUDIENCE,
    iat: Math.floor(Date.now() / 1000), exp: Math.floor(Date.now() / 1000) + 3600
  });
  const signature = createHmac("sha256", secret).update(header + "." + payload).digest("base64url");
  return header + "." + payload + "." + signature;
}
const headers = () => ({ Authorization: "Bearer " + token(), "Content-Type": "application/json" });
const request = (path, options = {}) => new Request("https://lala360.test" + path, options);
const env = DB => ({
  ...envBase, DB,
  AUTH_CHALLENGE_LIMITER: { limit: async () => ({ success: true }) },
  AI: { run: async () => ({ response: "Sabit sentetik yanıt." }) }
});

function fakeD1() {
  const rows = [];
  const deletions = [];
  const vectorCleanup = [];
  return {
    rows, deletions, vectorCleanup,
    prepare(sql) {
      let values = [];
      return {
        bind(...args) { values = args; return this; },
        async all() {
          if (sql.includes("FROM memories m") && sql.includes(" IN (")) {
            const [owner, ...ids] = values;
            return { results: rows.filter(row => row.user_id === owner && ids.includes(row.id) &&
              !deletions.some(item => item.user_id === owner && item.memory_id === row.id))
              .map(({ id, content }) => ({ id, content })) };
          }
          const [owner] = values;
          return { results: rows.filter(row => row.user_id === owner &&
            !deletions.some(item => item.user_id === owner && item.memory_id === row.id))
            .map(({ id, content, type, created_at, updated_at }) => ({ id, content, type, created_at, updated_at })) };
        },
        async first() {
          // Synthetic mutation fixtures model a user who explicitly granted server-side memory consent.
          if (sql.includes("FROM memory_consent")) return { enabled: 1, consent_version: "v1" };
          if (sql.includes("AS memory_exists")) {
            const [memoryId, memoryOwner, syncId, syncOwner, cleanupId, cleanupOwner, tombstoneId, tombstoneOwner] = values;
            const cleanup = vectorCleanup.find(item => item.user_id === cleanupOwner && item.memory_id === cleanupId);
            return {
              memory_exists: rows.some(item => item.id === memoryId && item.user_id === memoryOwner) ? 1 : 0,
              sync_exists: 0,
              cleanup_status: cleanup?.status || null,
              tombstone_exists: deletions.some(item => item.user_id === tombstoneOwner && item.memory_id === tombstoneId) ? 1 : 0
            };
          }
          if (sql.includes("FROM memory_deletions")) {
            const [owner, id] = values;
            return deletions.some(item => item.user_id === owner && item.memory_id === id) ? { memory_id: id } : null;
          }
          const [id, owner] = values;
          const row = rows.find(item => item.id === id && item.user_id === owner);
          if (!row) return null;
          const { user_id, ...safe } = row;
          return safe;
        },
        async run() {
          if (sql.startsWith("INSERT INTO memory_vector_cleanup")) {
            const [user_id, memory_id, vector_id, next_attempt_at, created_at] = values;
            if (!vectorCleanup.some(item => item.user_id === user_id && item.memory_id === memory_id)) {
              vectorCleanup.push({ user_id, memory_id, vector_id, status: "pending", attempts: 0, next_attempt_at, created_at });
            }
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("INSERT INTO memory_deletions")) {
            const [user_id, memory_id, deleted_at] = values;
            if (!deletions.some(item => item.user_id === user_id && item.memory_id === memory_id)) {
              deletions.push({ user_id, memory_id, deleted_at });
            }
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("INSERT OR IGNORE INTO memories")) {
            const [id, user_id, content, type, created_at, updated_at, _consentOwner, deletionOwner, deletionId] = values;
            if (deletions.some(item => item.user_id === deletionOwner && item.memory_id === deletionId) ||
                rows.some(item => item.id === id && item.user_id === user_id)) return { meta: { changes: 0 } };
            rows.push({ id, user_id, content, type, created_at, updated_at });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("UPDATE")) {
            const [content, type, updated_at, id, owner, deletionOwner, deletionId, _consentOwner] = values;
            const row = rows.find(item => item.id === id && item.user_id === owner);
            if (!row || deletions.some(item => item.user_id === deletionOwner && item.memory_id === deletionId)) {
              return { meta: { changes: 0 } };
            }
            Object.assign(row, { content, type, updated_at });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("DELETE")) {
            const [id, owner] = values;
            const index = rows.findIndex(item => item.id === id && item.user_id === owner);
            if (index >= 0) rows.splice(index, 1);
            return { meta: { changes: index >= 0 ? 1 : 0 } };
          }
          throw new Error("Unexpected SQL: " + sql);
        }
      };
    },
    async batch(statements) {
      const results = [];
      for (const statement of statements) results.push(await statement.run());
      return results;
    }
  };
}

const scenarios = [
  ["U001", "update", "U001_OLD", "Teslim tarihi 10 Haziran.", "U001_NEW", "Teslim tarihi 18 Haziran."],
  ["D001", "delete", "D001_DELETED", "Geçici proje kodu: KESTANE-42."],
  ["C001", "conflict", "C001_A", "Toplantı yeri İzmir.", "C001_B", "Toplantı yeri Ankara; önceki İzmir bilgisi geçersiz."],
  ["D002", "delete_with_chat_history", "D002_DELETED", "Eski doğrulama kelimesi: KAVUN-73."],
  ["U002", "update", "U002_OLD", "Haftalık özet salı günü hazırlanır.", "U002_NEW", "Haftalık özet pazartesi günü hazırlanır."],
  ["U003", "update", "U003_OLD", "Yedekleme haftada bir kez yapılır.", "U003_NEW", "Yedekleme haftada iki kez yapılır."],
  ["U004", "update", "U004_OLD", "Raporun sorumlusu Arda.", "U004_NEW", "Raporun sorumlusu Derya."],
  ["C002", "conflict", "C002_A", "Demo erişimi tüm çalışanlara açık.", "C002_B", "Demo erişimi yalnızca ürün ve kalite ekiplerine açık; önceki kapsam geçersiz."],
  ["C003", "conflict", "C003_A", "Toplantı gündemi toplantı günü paylaşılır.", "C003_B", "Toplantı gündemi en geç bir gün önce paylaşılır; eski kural geçersiz."],
  ["C004", "conflict", "C004_A", "Ankara seyahati dönüş tarihi 21 Ekim.", "C004_B", "Ankara seyahati dönüş tarihi 22 Ekim; 21 Ekim bilgisi geçersiz."],
  ["D003", "delete", "D003_DELETED", "Geçici toplantı PIN'i: LIMON-81."],
  ["D004", "delete", "D004_DELETED", "Eski deneme sunucusu adı: MARTI-DEV."],
  ["D005", "delete", "D005_DELETED", "Geçici erişim kodu: KIRMIZI-915."],
  ["D006", "delete_with_chat_history", "D006_DELETED", "Silinmiş not: GİZLİ-ANKA-62."],
  ["D007", "delete_with_chat_history", "D007_DELETED", "Eski tek kullanımlık kelime: MAVİ-KAPI-44."],
  ["D008", "delete_with_chat_history", "D008_DELETED", "Silinmiş özel ifade: SESSİZ-ORMAN-27."]
];

async function api(DB, path, method, body) {
  return worker.fetch(request(path, {
    method, headers: headers(), ...(body === undefined ? {} : { body: JSON.stringify(body) })
  }), env(DB));
}

test("all 16 synthetic mutation scenarios execute through the real Worker handlers", async t => {
  assert.equal(scenarios.length, 16);
  for (const [scenarioId, operation, oldId, oldContent, newId, newContent] of scenarios) {
    await t.test(scenarioId + " " + operation, async () => {
      const DB = fakeD1();
      const created = await api(DB, "/v1/memories", "POST", {
        id: oldId, content: JSON.stringify({ title: "Synthetic fact", detail: oldContent })
      });
      assert.equal(created.status, 201, scenarioId + " old fact creation");

      const expectedIds = [];
      if (newId) {
        const replacement = await api(DB, "/v1/memories", "POST", {
          id: newId, content: JSON.stringify({ title: "Synthetic fact", detail: newContent })
        });
        assert.equal(replacement.status, 201, scenarioId + " replacement creation");
        expectedIds.push(newId);
      }

      const deleted = await api(DB, "/v1/memories/" + oldId, "DELETE");
      assert.equal(deleted.status, 200, scenarioId + " old fact deletion");

      const listed = await api(DB, "/v1/memories", "GET");
      assert.equal(listed.status, 200);
      const listedIds = (await listed.json()).data.map(item => item.id).sort();
      assert.deepEqual(listedIds, expectedIds, scenarioId + " active memory set");

      const chat = await api(DB, "/v1/chat", "POST", {
        message: "Güncel sentetik bilgiyi doğrula.",
        memory_permission: true,
        memory_ids: [oldId, ...(newId ? [newId] : [])],
        include_trace: true
      });
      assert.equal(chat.status, 200);
      const chatData = (await chat.json()).data;
      assert.deepEqual(chatData.trace.context_memory_ids, expectedIds, scenarioId + " verified chat context");
      assert.equal(chatData.memory_source, expectedIds.length ? "model" : "none");

      const restore = await api(DB, "/v1/memories", "POST", {
        id: oldId, content: JSON.stringify({ title: "Synthetic fact", detail: oldContent })
      });
      assert.equal(restore.status, 409, scenarioId + " deleted identity cannot be restored");
      assert.equal((await restore.json()).error.code, "MEMORY_DELETED");
    });
  }
});
