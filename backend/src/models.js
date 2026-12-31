let catalog;
let catalogExpires = 0;

export function normalizeModel(model) {
  if (!model || typeof model.id !== "string" || !model.id ||
      !model.endpoints?.includes("/api/v1/chat/completions") ||
      !model.architecture?.output_modalities?.includes("text")) return null;
  const pricing = model.pricing || {};
  // Unknown, negative, or additional nonzero prices are never classified as free.
  const prices = Object.values(pricing);
  const free = pricing.prompt != null && pricing.completion != null &&
    prices.length > 0 && prices.every(value => value != null && value !== "" && Number(value) === 0);
  return {
    id: model.id, name: typeof model.name === "string" ? model.name : model.id,
    provider: model.id.split("/")[0], free,
    capabilities: {
      image: !!model.architecture?.input_modalities?.includes("image"),
      pdf: !!model.architecture?.input_modalities?.includes("file"),
      tools: !!model.supported_parameters?.includes("tools")
    }
  };
}

export async function getCatalog(fetcher = fetch) {
  if (catalog && Date.now() < catalogExpires) return catalog;
  const response = await fetcher("https://openrouter.ai/api/v1/models", {
    headers: { Accept: "application/json" }, signal: AbortSignal.timeout(20000)
  });
  if (!response.ok) throw new Error("Catalog unavailable");
  const body = await response.json();
  if (!Array.isArray(body.data)) throw new Error("Invalid catalog");
  catalog = body.data.map(normalizeModel).filter(Boolean);
  catalogExpires = Date.now() + 5 * 60 * 1000;
  return catalog;
}
