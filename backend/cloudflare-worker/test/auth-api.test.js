import test from "node:test";
import assert from "node:assert/strict";
import { createSign, generateKeyPairSync } from "node:crypto";
import { verifyGoogleIdToken } from "../src/auth_api.js";

const b64url = value => Buffer.from(typeof value === "string" ? value : JSON.stringify(value)).toString("base64url");

function signIdToken(privateKey, kid, claims) {
  const header = b64url({ alg: "RS256", typ: "JWT", kid });
  const payload = b64url(claims);
  const input = header + "." + payload;
  const signer = createSign("RSA-SHA256");
  signer.update(input);
  signer.end();
  return input + "." + signer.sign(privateKey).toString("base64url");
}

test("Google ID token validation enforces signature, issuer, audience, expiry, nonce, and azp", async () => {
  const { publicKey, privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
  const kid = "synthetic-google-key-20261230";
  const jwk = { ...publicKey.export({ format: "jwk" }), kid, kty: "RSA", use: "sig", alg: "RS256" };
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => new Response(JSON.stringify({ keys: [jwk] }), {
    status: 200,
    headers: { "content-type": "application/json", "cache-control": "public, max-age=60" }
  });

  try {
    const now = Math.floor(Date.now() / 1000);
    const base = {
      iss: "https://accounts.google.com",
      aud: "synthetic-web-client",
      sub: "synthetic-google-subject",
      exp: now + 600,
      iat: now,
      nonce: "synthetic-challenge-nonce"
    };

    const valid = await verifyGoogleIdToken(
      signIdToken(privateKey, kid, base),
      "synthetic-web-client",
      "synthetic-challenge-nonce"
    );
    assert.deepEqual(valid, { subject: "synthetic-google-subject" });

    const wrongIssuer = signIdToken(privateKey, kid, { ...base, iss: "https://attacker.example" });
    await assert.rejects(() => verifyGoogleIdToken(wrongIssuer, "synthetic-web-client", base.nonce));

    const wrongAudience = signIdToken(privateKey, kid, { ...base, aud: "another-client" });
    await assert.rejects(() => verifyGoogleIdToken(wrongAudience, "synthetic-web-client", base.nonce));

    const extraAudience = signIdToken(privateKey, kid, { ...base, aud: ["synthetic-web-client", "another-client"] });
    await assert.rejects(() => verifyGoogleIdToken(extraAudience, "synthetic-web-client", base.nonce));

    const expired = signIdToken(privateKey, kid, { ...base, exp: now - 1 });
    await assert.rejects(() => verifyGoogleIdToken(expired, "synthetic-web-client", base.nonce));

    const wrongNonce = signIdToken(privateKey, kid, { ...base, nonce: "different-nonce" });
    await assert.rejects(() => verifyGoogleIdToken(wrongNonce, "synthetic-web-client", base.nonce));

    const futureNotBefore = signIdToken(privateKey, kid, { ...base, nbf: now + 120 });
    await assert.rejects(() => verifyGoogleIdToken(futureNotBefore, "synthetic-web-client", base.nonce));

    const untrustedAzp = signIdToken(privateKey, kid, { ...base, azp: "unconfigured-android-client" });
    await assert.rejects(() => verifyGoogleIdToken(untrustedAzp, "synthetic-web-client", base.nonce, "synthetic-android-client"));

    const validAzp = signIdToken(privateKey, kid, { ...base, azp: "synthetic-android-client" });
    const android = await verifyGoogleIdToken(
      validAzp,
      "synthetic-web-client",
      base.nonce,
      "synthetic-android-client"
    );
    assert.deepEqual(android, { subject: "synthetic-google-subject" });

    const { privateKey: attackerPrivateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
    const forged = signIdToken(attackerPrivateKey, kid, base);
    await assert.rejects(() => verifyGoogleIdToken(forged, "synthetic-web-client", base.nonce));
  } finally {
    globalThis.fetch = originalFetch;
  }
});
