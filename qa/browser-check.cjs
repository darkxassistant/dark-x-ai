const { chromium } = require("playwright-core");
const assert = require("node:assert/strict");
function samplePdf() {
  const objects = [
    "<< /Type /Catalog /Pages 2 0 R >>",
    "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 300] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
    "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    "<< /Length 38 >>\nstream\nBT /F1 12 Tf 20 200 Td (Hello PDF) Tj ET\nendstream"
  ];
  let pdf = "%PDF-1.4\n";
  const offsets = [0];
  objects.forEach((object, i) => {
    offsets.push(Buffer.byteLength(pdf));
    pdf += (i + 1) + " 0 obj\n" + object + "\nendobj\n";
  });
  const xref = Buffer.byteLength(pdf);
  pdf += "xref\n0 6\n0000000000 65535 f \n";
  offsets.slice(1).forEach(offset => { pdf += String(offset).padStart(10, "0") + " 00000 n \n"; });
  pdf += "trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF";
  return Buffer.from(pdf);
}
(async () => {
  const browser = await chromium.launch({
    ...(process.env.CHROME_PATH ? { executablePath: process.env.CHROME_PATH } : { channel: "chrome" }),
    headless: true
  });
  const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  // Exercise voice controls with browser API doubles. Hardware needs a device test.
  await page.addInitScript(() => {
    window.SpeechRecognition = class {
      start() {
        queueMicrotask(() => {
          this.onresult?.({ results: [[{ transcript: "Spoken test" }]] });
          this.onend?.();
        });
      }
      stop() { this.onend?.(); }
    };
    Object.defineProperty(window, "speechSynthesis", { configurable: true, value: {
      cancel() {}, speak(utterance) { window.__spoken = utterance.text; }
    } });
    window.SpeechSynthesisUtterance = class { constructor(text) { this.text = text; } };
  });
  const errors = [];
  const requests = [];
  page.on("pageerror", e => errors.push(e.message));
  await page.route("https://dxr-api.darkxassistant.workers.dev/**", async route => {
    if (route.request().url().endsWith("/api/models")) {
      await route.fulfill({ json: { data: [
        { id: "openrouter/free", name: "Free Router", endpoints: ["/api/v1/chat/completions"], architecture: { input_modalities: ["text","image"], output_modalities: ["text"] }, pricing: { prompt: "0", completion: "0" } },
        { id: "paid/test", name: "Paid Test", endpoints: ["/api/v1/chat/completions"], architecture: { input_modalities: ["text"], output_modalities: ["text"] }, pricing: { prompt: "1", completion: "1" } }
      ] } });
    } else {
      const body = route.request().postDataJSON();
      requests.push(body);
      assert.equal(body.model, "openrouter/free");
      await route.fulfill({ json: { model: "test/free", choices: [{ message: { content: "**Hello**\n\n```js\nconst x = 1;\n```\n<script>alert(1)</script>" } }] } });
    }
  });
  await page.goto("http://127.0.0.1:8080");
  await page.locator("#model option[value='paid/test']").waitFor({ state: "attached" });
  await page.click("#dictate");
  await page.waitForFunction(() => document.querySelector("#prompt").value === "Spoken test");
  await page.fill("#prompt", "Test message");
  await page.click("#send");
  await page.locator(".message.assistant").waitFor();
  await page.getByRole("button", { name: "Read aloud" }).click();
  await page.waitForFunction(() => !!window.__spoken);
  assert.equal(await page.locator(".message.assistant pre code").count(), 1);
  assert.equal(await page.locator(".message.assistant script").count(), 0);
  await page.fill("#history-search", "Test message");
  assert.equal(await page.locator(".history-row").count(), 1);
  await page.click("#settings");
  await page.selectOption("#theme", "light");
  await page.click("[data-close='settings-dialog']");
  assert.equal(await page.locator("html").getAttribute("data-theme"), "light");
  await page.selectOption("#model", "paid/test");
  await page.locator("#paid-dialog").waitFor();
  await page.click("#cancel-paid");
  assert.equal(await page.locator("#model").inputValue(), "openrouter/free");
  await page.click("#new-chat");
  await page.locator("#image-input").setInputFiles({ name: "sample.png", mimeType: "image/png",
    buffer: Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jhioAAAAASUVORK5CYII=", "base64") });
  await page.locator("#attachment").waitFor();
  assert.match(await page.locator("#attachment-name").textContent(), /sample.png/);
  await page.click("#remove-image");
  await page.locator("#image-input").setInputFiles({ name: "sample.png", mimeType: "image/png",
    buffer: Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jhioAAAAASUVORK5CYII=", "base64") });
  await page.locator("#attachment").waitFor();
  await page.fill("#prompt", "Describe");
  await page.click("#send");
  await page.locator(".message.assistant").waitFor();
  assert.equal(requests.at(-1).messages.at(-1).content[1].type, "image_url");
  await page.click("#new-chat");
  await page.locator("#image-input").setInputFiles({ name: "sample.pdf", mimeType: "application/pdf", buffer: samplePdf() });
  await page.locator("#attachment").waitFor();
  await page.fill("#prompt", "Summarize");
  await page.click("#send");
  await page.locator(".message.assistant").waitFor();
  assert.match(requests.at(-1).messages.at(-1).content, /Hello PDF/);
  await page.setViewportSize({ width: 390, height: 844 });
  await page.click("#open-sidebar");
  await page.click("#close-sidebar");
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
  assert.deepEqual(errors, []);
  await browser.close();
  console.log("Browser chat, sanitization, settings, attachments, history and mobile checks passed.");
})().catch(e => { console.error(e); process.exit(1); });
