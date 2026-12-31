import test from "node:test";
import assert from "node:assert/strict";
import worker from "../src/index.js";

const encode = data => Buffer.from(JSON.stringify(data)).toString("base64url");

test("authenticated gateway handles free fallback, paid denial, and real source URLs", async () => {
  const keys = await crypto.subtle.generateKey({
    name: "RSASSA-PKCS1-v1_5", modulusLength: 2048,
    publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256"
  }, true, ["sign", "verify"]);
  const jwk = await crypto.subtle.exportKey("jwk", keys.publicKey);
  jwk.kid = "flow-key";
  const now = Math.floor(Date.now() / 1000);
  const input = encode({ alg: "RS256", kid: "flow-key" }) + "." + encode({
    aud: "project", iss: "https://securetoken.google.com/project",
    sub: "user", iat: now, auth_time: now, exp: now + 300
  });
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", keys.privateKey, new TextEncoder().encode(input));
  const token = input + "." + Buffer.from(sig).toString("base64url");
  const model = (id, price) => ({ id, name: id, endpoints: ["/api/v1/chat/completions"],
    architecture: { input_modalities: ["text", "image"], output_modalities: ["text"] },
    pricing: { prompt: price, completion: price } });
  const calls = [];
  const original = globalThis.fetch;
  globalThis.fetch = async (url, options) => {
    const path = String(url);
    if (path.includes("service_accounts")) return Response.json({ keys: [jwk] });
    if (path.endsWith("/api/v1/models")) return Response.json({ data: [
      model("free/test", "0"), model("openrouter/free", "0"), model("paid/test", "1")
    ] });
    if (path.includes("brave.com")) return Response.json({ web: { results: [
      { title: "Source", url: "https://example.com", description: "Reference" },
      { title: "Bad", url: "javascript:alert(1)" }
    ] } });
    if (path.endsWith("/chat/completions")) {
      const id = JSON.parse(options.body).model;
      calls.push(id);
      return id === "free/test" ? new Response("busy", { status: 429 }) :
        Response.json({ model: "resolved/free", choices: [{ message: { content: "Answer" } }] });
    }
    throw new Error("Unexpected request");
  };
  const env = { FIREBASE_PROJECT_ID: "project", OPENROUTER_API_KEY: "test-only",
    BRAVE_SEARCH_API_KEY: "test-only", USER_RATE_LIMIT: { limit: async () => ({ success: true }) } };
  const post = (path, body) => worker.fetch(new Request("https://gateway" + path, {
    method: "POST", headers: { Authorization: "Bearer " + token, "Content-Type": "application/json" },
    body: JSON.stringify(body)
  }), env);
  try {
    const messages = [{ role: "user", content: "Hello" }];
    const response = await post("/api/chat", { model: "free/test", messages });
    assert.equal(response.status, 200);
    assert.equal((await response.json()).fallback, true);
    assert.deepEqual(calls, ["free/test", "openrouter/free"]);
    assert.equal((await post("/api/chat", { model: "paid/test", messages, paidConfirmed: true })).status, 403);
    const search = await post("/api/search", { query: "test" });
    assert.equal(search.status, 200);
    assert.equal((await search.json()).data.length, 1);
    env.USER_RATE_LIMIT = { limit: async () => ({ success: false }) };
    assert.equal((await post("/api/chat", { model: "openrouter/free", messages })).status, 429);
  } finally { globalThis.fetch = original; }
});
