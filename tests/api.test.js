import test from "node:test";
import assert from "node:assert/strict";
import { loadModels, requestModels, requestCompletion } from "../api.js";

test("catalog includes text chat models and identifies free pricing", async () => {
  const original = globalThis.fetch;
  globalThis.fetch = async () => Response.json({ data: [
    { id: "a", name: "Free", endpoints: ["/api/v1/chat/completions"], architecture: { output_modalities: ["text"] }, pricing: { prompt: "0", completion: "0" } },
    { id: "b", name: "Paid", endpoints: ["/api/v1/chat/completions"], architecture: { output_modalities: ["text"] }, pricing: { prompt: "0.1", completion: "0.2" } },
    { id: "c", endpoints: [], architecture: { output_modalities: ["image"] } }
  ] });
  try {
    const models = await requestModels("https://test.invalid");
    assert.deepEqual(models.map(({ id, name, free }) => ({ id, name, free })), [
      { id: "a", name: "Free", free: true }, { id: "b", name: "Paid", free: false }
    ]);
  } finally {
    globalThis.fetch = original;
  }
});

test("chat sends the verified text request shape and reads the answer", async () => {
  const original = globalThis.fetch;
  globalThis.fetch = async (url, options) => {
    assert.ok(url.endsWith("/api/chat"));
    assert.equal(options.method, "POST");
    assert.deepEqual(JSON.parse(options.body), {
      model: "openrouter/free",
      messages: [{ role: "user", content: "Hello" }]
    });
    return Response.json({ choices: [{ message: { content: "Hi" } }] });
  };
  try {
    const result = await requestCompletion("https://test.invalid", "openrouter/free", [{ role: "user", content: "Hello" }]);
    assert.equal(result.content, "Hi");
  } finally {
    globalThis.fetch = original;
  }
});

test("invalid responses produce useful errors", async () => {
  const original = globalThis.fetch;
  try {
    globalThis.fetch = async () => new Response("Unavailable", { status: 503 });
    await assert.rejects(loadModels(), /Configure the staging gateway/);
    await assert.rejects(requestModels("https://test.invalid"), /HTTP 503/);
    globalThis.fetch = async () => Response.json({ choices: [] });
    await assert.rejects(requestCompletion("https://test.invalid", "openrouter/free", []), /no text response/);
  } finally {
    globalThis.fetch = original;
  }
});
