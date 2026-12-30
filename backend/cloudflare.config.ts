import { bindings, defineConfig } from "cf/config";

// Isolated target. Review the name and namespace before any future deployment.
export default defineConfig({
  worker: {
    name: "dxr-gateway-staging",
    compatibilityDate: "2026-12-30",
    entrypoint: "./src/index.js",
    env: {
      FIREBASE_PROJECT_ID: bindings.text("dark-x-ai-666"),
      ALLOWED_ORIGINS: bindings.text("http://127.0.0.1:8080,http://localhost:8080"),
      ALLOW_PAID: bindings.text("false"),
      OPENROUTER_API_KEY: bindings.secret(),
      ...(process.env.DXR_ENABLE_SEARCH === "true" ? { BRAVE_SEARCH_API_KEY: bindings.secret() } : {}),
      ...(process.env.DXR_ENABLE_CUSTOM_PROVIDER === "true" ? {
        CUSTOM_PROVIDER_API_KEY: bindings.secret(),
        CUSTOM_PROVIDER_BASE_URL: bindings.text(process.env.CUSTOM_PROVIDER_BASE_URL || ""),
        CUSTOM_PROVIDER_NAME: bindings.text(process.env.CUSTOM_PROVIDER_NAME || "Custom"),
        CUSTOM_MODEL_CATALOG: bindings.text(process.env.CUSTOM_MODEL_CATALOG || "[]")
      } : {}),
      USER_RATE_LIMIT: bindings.rateLimit({
        namespace: "938471",
        simple: { limit: 20, period: 60 }
      })
    }
  }
});
