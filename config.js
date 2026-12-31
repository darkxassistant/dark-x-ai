// Public staging app settings. Supply the web API key through the build
// environment. Never put service-account keys or provider secrets here.
export const firebaseConfig = {
  apiKey: "",
  authDomain: "dark-x-ai-staging-666.firebaseapp.com",
  projectId: "dark-x-ai-staging-666",
  storageBucket: "dark-x-ai-staging-666.firebasestorage.app",
  messagingSenderId: "297868659200",
  appId: "1:297868659200:web:409dfe2d5b67aa5dc366e5"
};

export const apiBase = "https://dxr-api.darkxassistant.workers.dev";
// Set to an isolated authenticated gateway when it is approved and available.
export const secureApiBase = "";
// Development-only opt-in for the legacy unauthenticated API.
export const allowLegacyApi = false;
