import { apiBase } from "./config.js";

async function readJson(response) {
  if (!response.ok) {
    throw new Error("The API returned HTTP " + response.status + ". Please try again.");
  }
  try {
    return await response.json();
  } catch {
    throw new Error("The API returned an unreadable response.");
  }
}

// The API returns an OpenRouter-style model catalog in its data field.
export async function loadModels(signal) {
  const response = await fetch(apiBase + "/api/models", { signal });
  const body = await readJson(response);
  if (!Array.isArray(body.data)) throw new Error("Unexpected model catalog format.");
  return body.data
    .filter(model => model && typeof model.id === "string" &&
      Array.isArray(model.endpoints) && model.endpoints.includes("/api/v1/chat/completions") &&
      model.architecture?.output_modalities?.includes("text"))
    .map(model => ({
      id: model.id,
      name: typeof model.name === "string" ? model.name : model.id,
      free: model.pricing?.prompt != null && model.pricing?.completion != null &&
        Number(model.pricing.prompt) === 0 && Number(model.pricing.completion) === 0
    }));
}

// This request shape and choices[0].message.content were verified against
// the existing Worker. Image content and streaming have not been verified.
export async function sendChat(model, messages, signal) {
  const response = await fetch(apiBase + "/api/chat", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ model, messages }),
    signal
  });
  const body = await readJson(response);
  const content = body.choices?.[0]?.message?.content;
  if (typeof content !== "string" || !content.trim()) {
    throw new Error("The API returned no text response.");
  }
  return content;
}
