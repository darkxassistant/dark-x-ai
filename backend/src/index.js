import { verifyIdToken } from "./auth.js";
import { listModels, callProvider } from "./providers.js";

const maxBytes = 8 * 1024 * 1024;
const json = (body, status, headers) => Response.json(body, { status, headers });

function validImageData(url) {
  const match = /^data:image\/(jpeg|png|webp);base64,([A-Za-z0-9+/]+={0,2})$/i.exec(url);
  if (!match || match[2].length % 4 !== 0) return false;
  try {
    const head = atob(match[2].slice(0, 32));
    const bytes = Array.from(head, c => c.charCodeAt(0));
    if (match[1].toLowerCase() === "png") return [137,80,78,71,13,10,26,10].every((v, i) => bytes[i] === v);
    if (match[1].toLowerCase() === "jpeg") return bytes[0] === 255 && bytes[1] === 216 && bytes[2] === 255;
    return head.startsWith("RIFF") && head.slice(8, 12) === "WEBP";
  } catch { return false; }
}

async function readBody(request) {
  if (Number(request.headers.get("content-length") || 0) > maxBytes) throw new RangeError();
  const reader = request.body?.getReader();
  if (!reader) throw new Error("Missing body");
  const chunks = [];
  let size = 0;
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > maxBytes) {
      await reader.cancel();
      throw new RangeError();
    }
    chunks.push(value);
  }
  const bytes = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.length; }
  return JSON.parse(new TextDecoder().decode(bytes));
}

export function validMessages(messages, model) {
  if (!Array.isArray(messages) || !messages.length || messages.length > 40) return false;
  let images = 0;
  for (const message of messages) {
    if (!message || !["user", "assistant"].includes(message.role)) return false;
    if (typeof message.content === "string") {
      if (!message.content.length || message.content.length > 30000) return false;
    } else {
      if (message.role !== "user" || !model.capabilities.image ||
          !Array.isArray(message.content) || !message.content.length || message.content.length > 4) return false;
      for (const part of message.content) {
        if (part?.type === "text" && typeof part.text === "string" && part.text.length <= 30000) continue;
        if (part?.type === "image_url" && typeof part.image_url?.url === "string" &&
            validImageData(part.image_url.url) &&
            ++images <= 3) continue;
        return false;
      }
    }
  }
  return messages.at(-1).role === "user";
}

export function safeSources(results) {
  return (Array.isArray(results) ? results : []).slice(0, 8).flatMap(item => {
    try {
      const url = new URL(item.url);
      if (!["https:", "http:"].includes(url.protocol) || url.username || url.password) return [];
      return [{ title: String(item.title || url.hostname).slice(0, 200),
        url: url.href, description: String(item.description || "").slice(0, 1000) }];
    } catch { return []; }
  });
}

// This gateway is intended for a NEW isolated Worker. It never uses a
// production binding by default and fails closed when security is missing.
export default {
  async fetch(request, env) {
    const origin = request.headers.get("origin");
    const allowed = (env.ALLOWED_ORIGINS || "").split(",").map(s => s.trim()).filter(Boolean);
    const headers = { "Cache-Control": "no-store", "Vary": "Origin" };
    if (origin && !allowed.includes(origin)) return json({ error: "Origin denied" }, 403, headers);
    if (origin) headers["Access-Control-Allow-Origin"] = origin;
    headers["Access-Control-Allow-Headers"] = "Authorization, Content-Type";
    headers["Access-Control-Allow-Methods"] = "GET, POST, OPTIONS";
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers });
    const path = new URL(request.url).pathname;
    if (path === "/health" && request.method === "GET") return json({ status: "ok" }, 200, headers);
    if (path === "/api/models" && request.method === "GET") {
      try { return json({ data: await listModels(env) }, 200, headers); }
      catch { return json({ error: "Model catalog unavailable" }, 502, headers); }
    }
    if (!["/api/chat", "/api/search"].includes(path) || request.method !== "POST") {
      return json({ error: "Not found" }, 404, headers);
    }
    let uid;
    try {
      const match = request.headers.get("authorization")?.match(/^Bearer ([^ ]+)$/);
      if (!match) throw new Error();
      ({ uid } = await verifyIdToken(match[1], env.FIREBASE_PROJECT_ID));
    } catch { return json({ error: "Authentication required" }, 401, headers); }
    // A binding is mandatory. Cloudflare limits are approximate and per location.
    if (!env.USER_RATE_LIMIT) return json({ error: "Service not configured" }, 503, headers);
    try {
      const limit = await env.USER_RATE_LIMIT.limit({ key: uid + ":" + path });
      if (!limit.success) return json({ error: "Rate limit exceeded" }, 429, { ...headers, "Retry-After": "60" });
    } catch { return json({ error: "Rate limiter unavailable" }, 503, headers); }
    let body;
    try { body = await readBody(request); }
    catch (error) {
      return json({ error: error instanceof RangeError ? "Request too large" : "Invalid JSON" },
        error instanceof RangeError ? 413 : 400, headers);
    }
    if (!body || typeof body !== "object") return json({ error: "Invalid request" }, 400, headers);
    if (path === "/api/search") {
      if (!env.BRAVE_SEARCH_API_KEY) return json({ error: "Search not configured" }, 503, headers);
      if (typeof body.query !== "string" || !body.query.trim() || body.query.length > 300) {
        return json({ error: "Invalid search query" }, 400, headers);
      }
      try {
        const url = new URL("https://api.search.brave.com/res/v1/web/search");
        url.searchParams.set("q", body.query);
        url.searchParams.set("count", "5");
        const response = await fetch(url, { headers: { "X-Subscription-Token": env.BRAVE_SEARCH_API_KEY,
          Accept: "application/json" }, signal: AbortSignal.timeout(15000) });
        if (!response.ok) throw new Error();
        return json({ data: safeSources((await response.json()).web?.results) }, 200, headers);
      } catch { return json({ error: "Search unavailable" }, 502, headers); }
    }
    try {
      const catalog = await listModels(env);
      const model = catalog.find(item => item.id === body.model);
      if (!model) return json({ error: "Model unavailable" }, 400, headers);
      if ((!model.id.startsWith("custom:") && !env.OPENROUTER_API_KEY) ||
          (model.id.startsWith("custom:") && !env.CUSTOM_PROVIDER_API_KEY)) {
        return json({ error: "Provider not configured" }, 503, headers);
      }
      if (!model.free && !(env.ALLOW_PAID === "true" && body.paidConfirmed === true)) {
        return json({ error: "Paid model requires confirmation and server permission" }, 403, headers);
      }
      if (!validMessages(body.messages, model)) return json({ error: "Invalid messages or unsupported images" }, 400, headers);
      let response = await callProvider(model, body.messages, env);
      let fallback = false;
      // Only retry known-free models. Never silently switch to a paid model.
      if (!response.ok && model.free && model.id !== "openrouter/free" &&
          [429, 502, 503, 504].includes(response.status)) {
        const router = catalog.find(item => item.id === "openrouter/free" && item.free);
        const hasImages = body.messages.some(message => Array.isArray(message.content) &&
          message.content.some(part => part.type === "image_url"));
        if (router && (!hasImages || router.capabilities.image)) {
          response = await callProvider(router, body.messages, env);
          fallback = true;
        }
      }
      if (!response.ok) return json({ error: "Model request failed" }, response.status === 429 ? 429 : 502, headers);
      const result = await response.json();
      const content = result.choices?.[0]?.message?.content;
      if (typeof content !== "string" || !content.trim()) return json({ error: "Empty model response" }, 502, headers);
      return json({ choices: [{ message: { role: "assistant", content } }],
        model: result.model || model.id, fallback }, 200, headers);
    } catch { return json({ error: "Model service unavailable" }, 502, headers); }
  }
};
