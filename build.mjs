import { mkdir, copyFile, readFile, writeFile } from "node:fs/promises";

// Copy only public assets. Never copy .env or the entire repository.
let local = {};
try {
  const text = await readFile(".env", "utf8");
  local = Object.fromEntries(text.split(/\r?\n/).filter(line => /^[A-Z_]+=/.test(line))
    .map(line => [line.slice(0, line.indexOf("=")), line.slice(line.indexOf("=") + 1).trim()]));
} catch (error) {
  if (error.code !== "ENOENT") throw error;
}
const env = { ...local, ...process.env };
const defaults = await import("./config.js");
const firebaseConfig = {
  apiKey: env.DXR_FIREBASE_API_KEY || defaults.firebaseConfig.apiKey,
  authDomain: env.DXR_FIREBASE_AUTH_DOMAIN || defaults.firebaseConfig.authDomain,
  projectId: env.DXR_FIREBASE_PROJECT_ID || defaults.firebaseConfig.projectId,
  storageBucket: env.DXR_FIREBASE_STORAGE_BUCKET || defaults.firebaseConfig.storageBucket,
  messagingSenderId: env.DXR_FIREBASE_MESSAGING_SENDER_ID || defaults.firebaseConfig.messagingSenderId,
  appId: env.DXR_FIREBASE_APP_ID || defaults.firebaseConfig.appId
};
if (firebaseConfig.projectId === "dark-x-ai-666") {
  throw new Error("This branch must use the staging Firebase project.");
}
const secureApiBase = (env.DXR_SECURE_API_BASE || defaults.secureApiBase).replace(/\/$/, "");
if (secureApiBase && new URL(secureApiBase).protocol !== "https:" &&
    !/^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(secureApiBase)) {
  throw new Error("The secure gateway must use HTTPS outside localhost.");
}
await mkdir("dist/vendor", { recursive: true });
for (const name of ["index.html", "styles.css", "app.js", "api.js", "firebase-auth.js",
  "firebase-data.js", "history-store.js", "attachments.js", "voice.js", "markdown.js", "models.js"]) {
  await copyFile(name, "dist/" + name);
}
for (const name of ["pdf.mjs", "pdf.worker.mjs"]) {
  await copyFile("node_modules/pdfjs-dist/build/" + name, "dist/vendor/" + name);
}
for (const [source, target] of [
  ["node_modules/marked/lib/marked.esm.js", "marked.mjs"],
  ["node_modules/dompurify/dist/purify.es.mjs", "purify.mjs"],
  ["node_modules/@highlightjs/cdn-assets/highlight.min.js", "highlight.min.js"],
  ["node_modules/@highlightjs/cdn-assets/styles/github-dark.min.css", "highlight.css"]
]) await copyFile(source, "dist/vendor/" + target);
for (const [source, target] of [
  ["node_modules/pdfjs-dist/LICENSE", "pdfjs-LICENSE"],
  ["node_modules/marked/LICENSE", "marked-LICENSE"],
  ["node_modules/dompurify/LICENSE", "dompurify-LICENSE"],
  ["node_modules/dompurify/LICENSE-MPL", "dompurify-LICENSE-MPL"],
  ["node_modules/@highlightjs/cdn-assets/LICENSE", "highlight-LICENSE"]
]) await copyFile(source, "dist/vendor/" + target);
await copyFile("_headers", "dist/_headers");
await writeFile("dist/config.js",
  "export const firebaseConfig = " + JSON.stringify(firebaseConfig) + ";\n" +
  "export const apiBase = " + JSON.stringify(defaults.apiBase) + ";\n" +
  "export const secureApiBase = " + JSON.stringify(secureApiBase) + ";\n" +
  "export const allowLegacyApi = " + JSON.stringify(env.DXR_ALLOW_LEGACY_API === "true") + ";\n");
console.log("Public website built in dist/");
