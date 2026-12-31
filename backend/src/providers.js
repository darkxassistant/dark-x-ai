import { getCatalog } from "./models.js";

// Optional administrator-configured OpenAI-compatible provider.
// Custom models are paid unless their price metadata explicitly says otherwise.
export function customModels(env) {
  if (!env.CUSTOM_PROVIDER_BASE_URL || !env.CUSTOM_PROVIDER_API_KEY || !env.CUSTOM_MODEL_CATALOG) return [];
  try {
    const url = new URL(env.CUSTOM_PROVIDER_BASE_URL);
    if (url.protocol !== "https:" || url.username || url.password || url.search || url.hash) return [];
    const data = JSON.parse(env.CUSTOM_MODEL_CATALOG);
    if (!Array.isArray(data)) return [];
    return data.filter(m => typeof m.id === "string" && m.id.length > 0 &&
      m.id.length <= 150 && typeof m.name === "string").map(m => ({
        id: "custom:" + m.id, name: m.name.slice(0, 200),
        provider: String(env.CUSTOM_PROVIDER_NAME || "Custom").slice(0, 80),
        free: m.promptPrice === 0 && m.completionPrice === 0,
        capabilities: { image: m.image === true, pdf: false, tools: false }
      }));
  } catch { return []; }
}

export async function listModels(env) {
  return [...await getCatalog(), ...customModels(env)];
}

export function callProvider(model, messages, env) {
  const custom = model.id.startsWith("custom:");
  const base = custom ? env.CUSTOM_PROVIDER_BASE_URL.replace(/\/+$/, "") : "https://openrouter.ai/api/v1";
  const key = custom ? env.CUSTOM_PROVIDER_API_KEY : env.OPENROUTER_API_KEY;
  const clean = messages.map(message => ({
    role: message.role,
    content: typeof message.content === "string" ? message.content : message.content.map(part =>
      part.type === "text" ? { type: "text", text: part.text } :
        { type: "image_url", image_url: { url: part.image_url.url } })
  }));
  return fetch(base + "/chat/completions", {
    method: "POST",
    headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" },
    body: JSON.stringify({ model: custom ? model.id.slice(7) : model.id, messages: clean, max_tokens: 2048, stream: false }),
    signal: AbortSignal.timeout(60000)
  });
}
