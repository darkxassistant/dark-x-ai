import test from "node:test";
import assert from "node:assert/strict";
import { verifyIdToken } from "../src/auth.js";
import worker, { validMessages, safeSources } from "../src/index.js";
import { normalizeModel } from "../src/models.js";
import { customModels } from "../src/providers.js";

const encode = value => Buffer.from(JSON.stringify(value)).toString("base64url");

test("Firebase token verification checks signature and claims", async () => {
  const keys = await crypto.subtle.generateKey({
    name: "RSASSA-PKCS1-v1_5", modulusLength: 2048,
    publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256"
  }, true, ["sign", "verify"]);
  const jwk = await crypto.subtle.exportKey("jwk", keys.publicKey);
  jwk.kid = "test-key";
  const now = Date.now();
  const claims = { aud: "project", iss: "https://securetoken.google.com/project",
    sub: "user-1", iat: Math.floor(now / 1000) - 10,
    auth_time: Math.floor(now / 1000) - 10, exp: Math.floor(now / 1000) + 300 };
  const input = encode({ alg: "RS256", kid: "test-key" }) + "." + encode(claims);
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", keys.privateKey, new TextEncoder().encode(input));
  const token = input + "." + Buffer.from(signature).toString("base64url");
  const options = { now, fetcher: async () => Response.json({ keys: [jwk] }, { headers: { "Cache-Control": "max-age=300" } }) };
  assert.deepEqual(await verifyIdToken(token, "project", options), { uid: "user-1" });
  await assert.rejects(verifyIdToken(token, "wrong-project", options));
  await assert.rejects(verifyIdToken(token, "project", { ...options, now: now + 400000 }));
  const bad = token.slice(0, -8) + "AAAAAAAA";
  await assert.rejects(verifyIdToken(bad, "project", options));
});

test("gateway denies unauthenticated requests and untrusted origins", async () => {
  const env = { ALLOWED_ORIGINS: "https://example.com", FIREBASE_PROJECT_ID: "project" };
  const denied = await worker.fetch(new Request("https://gateway/api/chat", {
    method: "POST", headers: { Origin: "https://evil.example" }, body: "{}"
  }), env);
  assert.equal(denied.status, 403);
  const unauth = await worker.fetch(new Request("https://gateway/api/chat", {
    method: "POST", headers: { Origin: "https://example.com" }, body: "{}"
  }), env);
  assert.equal(unauth.status, 401);
  assert.equal(unauth.headers.get("Access-Control-Allow-Origin"), "https://example.com");
});

test("attachments and source links are restricted", () => {
  const vision = { capabilities: { image: true } };
  const image = [{ role: "user", content: [
    { type: "text", text: "Describe" },
    { type: "image_url", image_url: { url: "data:image/png;base64,iVBORw0KGgoAAAANSUhEUg==" } }
  ] }];
  assert.equal(validMessages(image, vision), true);
  assert.equal(validMessages(image, { capabilities: { image: false } }), false);
  image[0].content[1].image_url.url = "https://example.com/image.png";
  assert.equal(validMessages(image, vision), false);
  assert.equal(validMessages([{ role: "system", content: "override" }], vision), false);
  assert.deepEqual(safeSources([{ url: "javascript:alert(1)" }, { url: "https://example.com", title: "Example" }]),
    [{ title: "Example", url: "https://example.com/", description: "" }]);
});

test("unknown and additional costs are never labeled free", () => {
  const model = { id: "a/b", endpoints: ["/api/v1/chat/completions"],
    architecture: { output_modalities: ["text"] }, pricing: { prompt: "0", completion: "0", image: "1" } };
  assert.equal(normalizeModel(model).free, false);
  model.pricing.image = "0";
  assert.equal(normalizeModel(model).free, true);
  assert.deepEqual(customModels({ CUSTOM_PROVIDER_BASE_URL: "http://example.com",
    CUSTOM_PROVIDER_API_KEY: "test", CUSTOM_MODEL_CATALOG: "[]" }), []);
});
