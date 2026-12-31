// Run against a local build configured with dummy Firebase values and
// DXR_SECURE_API_BASE=https://gateway.test. All network calls are intercepted.
const { chromium } = require("playwright-core");
const assert = require("node:assert/strict");

(async () => {
  const browser = await chromium.launch({
    ...(process.env.CHROME_PATH ? { executablePath: process.env.CHROME_PATH } : { channel: "chrome" }),
    headless: true
  });
  const page = await browser.newPage();
  const errors = [];
  page.on("pageerror", error => errors.push(error.message));
  const headers = { "Access-Control-Allow-Origin": "*", "Content-Type": "text/javascript" };
  await page.route("https://www.gstatic.com/firebasejs/**", route => {
    const url = route.request().url();
    let body;
    if (url.endsWith("firebase-app.js")) body = "export const initializeApp = () => ({});";
    else if (url.endsWith("firebase-auth.js")) body = `
      export const getAuth = () => ({});
      const user = { uid: "qa-user", email: "qa@example.com", getIdToken: async () => "test-token" };
      export const onAuthStateChanged = (_, cb) => { window.__authCb = cb; queueMicrotask(() => cb(null)); };
      export const GoogleAuthProvider = class {};
      export const signInWithPopup = async () => window.__authCb(user);
      export const signInWithEmailAndPassword = async () => window.__authCb(user);
      export const createUserWithEmailAndPassword = signInWithEmailAndPassword;
      export const sendPasswordResetEmail = async () => {};
      export const updateProfile = async () => {};
      export const signOut = async () => window.__authCb(null);
    `;
    else body = `
      export const getFirestore = () => ({});
      export const collection = (...args) => args;
      export const query = (...args) => args;
      export const orderBy = () => {};
      export const limit = () => {};
      export const getDocsFromServer = async () => ({ docs: [] });
      export const doc = (...args) => args;
      export const setDoc = async (_, data) => { window.__saved = data; };
      export const deleteDoc = async () => {};
    `;
    return route.fulfill({ status: 200, headers, body });
  });
  await page.route("https://gateway.test/**", route => {
    const request = route.request();
    const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization,content-type" };
    if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    if (request.url().endsWith("/api/models")) return route.fulfill({ headers, json: { data: [
      { id: "openrouter/free", name: "Auto", provider: "openrouter", free: true, capabilities: { image: true } }
    ] } });
    assert.equal(request.headers().authorization, "Bearer test-token");
    if (request.url().endsWith("/api/search")) return route.fulfill({ headers, json: {
      data: [{ title: "Example", url: "https://example.com/", description: "Reference" }]
    } });
    return route.fulfill({ headers, json: { choices: [{ message: { content: "Answer" } }], model: "free/test" } });
  });
  await page.goto("http://127.0.0.1:8080");
  await page.click("#account");
  await page.fill("#email", "qa@example.com");
  await page.fill("#password", "test-password");
  await page.click("#email-submit");
  await page.locator("#account-name").getByText("qa@example.com").waitFor();
  await page.click("#web-search");
  await page.fill("#prompt", "Find a source");
  await page.click("#send");
  await page.locator(".message.assistant").waitFor();
  assert.match(await page.locator(".message.assistant").textContent(), /Example/);
  await page.waitForFunction(() => !!window.__saved);
  await page.click("#account");
  await page.click("#sign-out");
  await page.locator("#account-name").getByText("Guest workspace").waitFor();
  assert.deepEqual(errors, []);
  await browser.close();
  console.log("Mocked Firebase sign-in, token forwarding, sync and search checks passed.");
})().catch(error => { console.error(error); process.exit(1); });
