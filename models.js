// Normalize both the legacy OpenRouter catalog and the secure gateway catalog.
export const autoModel = "openrouter/free";

export function normalizeModels(data) {
  if (!Array.isArray(data)) throw new Error("Unexpected model catalog.");
  const seen = new Set();
  return data.flatMap(model => {
    if (!model || typeof model.id !== "string" || seen.has(model.id)) return [];
    const legacy = Array.isArray(model.endpoints);
    if (legacy && (!model.endpoints.includes("/api/v1/chat/completions") ||
        !model.architecture?.output_modalities?.includes("text"))) return [];
    if (!legacy && !model.capabilities) return [];
    seen.add(model.id);
    const prices = Object.values(model.pricing || {});
    const free = legacy
      ? model.pricing?.prompt != null && model.pricing?.completion != null &&
        prices.every(price => price != null && price !== "" && Number(price) === 0)
      : model.free === true;
    return [{
      id: model.id, name: typeof model.name === "string" ? model.name : model.id,
      provider: model.provider || model.id.split("/")[0],
      free,
      capabilities: legacy ? {
        image: !!model.architecture?.input_modalities?.includes("image"),
        pdf: !!model.architecture?.input_modalities?.includes("file"),
        tools: !!model.supported_parameters?.includes("tools")
      } : model.capabilities
    }];
  });
}
