import { apiBase, secureApiBase, allowLegacyApi } from "./config.js";
import { normalizeModels } from "./models.js";

const base = secureApiBase || apiBase;
export const secured = !!secureApiBase;
export const chatAvailable = secured || allowLegacyApi;

async function readJson(response) {
  if (!response.ok) {
    const error = new Error("The API returned HTTP " + response.status + ". Please try again.");
    error.status = response.status;
    throw error;
  }
  try {
    return await response.json();
  } catch {
    throw new Error("The API returned an unreadable response.");
  }
}

// The API returns an OpenRouter-style model catalog in its data field.
export async function loadModels(signal) {
  if (!secured && !allowLegacyApi) throw new Error("Configure the staging gateway to load models.");
  return requestModels(base, signal);
}

export async function requestModels(endpoint, signal) {
  const response = await fetch(endpoint + "/api/models", { signal });
  const body = await readJson(response);
  if (!Array.isArray(body.data)) throw new Error("Unexpected model catalog format.");
  return normalizeModels(body.data);
}

// This request shape and choices[0].message.content were verified against
// the existing Worker. Image content and streaming have not been verified.
export async function sendCompletion(model, messages, signal, options = {}) {
  if (!chatAvailable) throw new Error("Configure the secure gateway before sending messages.");
  return requestCompletion(base, model, messages, signal, { ...options, secure: secured });
}

// The transport is separate so tests can exercise it without a live gateway.
export async function requestCompletion(endpoint, model, messages, signal, options = {}) {
  if (options.secure && !options.token) throw new Error("Sign in to use the secure gateway.");
  const headers = { "Content-Type": "application/json" };
  if (options.secure && options.token) headers.Authorization = "Bearer " + options.token;
  const response = await fetch(endpoint + "/api/chat", {
    method: "POST",
    headers,
    body: JSON.stringify({ model, messages, ...(options.secure ? { paidConfirmed: options.paidConfirmed === true } : {}) }),
    signal
  });
  const body = await readJson(response);
  const content = body.choices?.[0]?.message?.content;
  if (typeof content !== "string" || !content.trim()) {
    throw new Error("The API returned no text response.");
  }
  return { content, model: body.model || model, fallback: body.fallback === true };
}

export async function sendChat(model, messages, signal) {
  return (await sendCompletion(model, messages, signal)).content;
}

export async function searchWeb(query, token, signal) {
  if (!secured || !token) throw new Error("Web search requires the secure gateway and sign-in.");
  const response = await fetch(base + "/api/search", {
    method: "POST", headers: { "Content-Type": "application/json", Authorization: "Bearer " + token },
    body: JSON.stringify({ query }), signal
  });
  return (await readJson(response)).data || [];
}
