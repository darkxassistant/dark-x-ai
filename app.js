import { loadModels, sendCompletion, searchWeb, secured, chatAvailable } from "./api.js";
import { autoModel } from "./models.js";
import { createAccountService } from "./firebase-auth.js";
import { cachedChats, cacheChats, queueChange, flushChanges, syncChats } from "./history-store.js";
import { readAttachment, makeUserContent } from "./attachments.js";
import { renderMarkdown } from "./markdown.js";
import { startDictation, speak, stopSpeaking } from "./voice.js";

const $ = id => document.getElementById(id);
const state = {
  user: null, service: null, chats: [], active: null, model: autoModel,
  models: new Map(), attachment: null, pending: null, loading: false,
  search: false, signUp: false, recognition: null, voiceReply: false, accountVersion: 0
};
const imageMemory = new WeakMap();
let proposedModel = null;

function node(tag, className = "", text = "") {
  const el = document.createElement(tag);
  el.className = className;
  el.textContent = text;
  return el;
}
function icon(name) {
  const ns = "http://www.w3.org/2000/svg";
  const svg = document.createElementNS(ns, "svg");
  const use = document.createElementNS(ns, "use");
  use.setAttribute("href", "#i-" + name);
  svg.append(use);
  svg.setAttribute("aria-hidden", "true");
  return svg;
}
function providerDomain(model) {
  const key = String(model?.provider || model?.id?.split("/")[0] || "").toLowerCase();
  const known = [
    [/openai|chatgpt/, "openai.com"], [/anthropic|claude/, "anthropic.com"],
    [/google|gemini|deepmind/, "google.com"], [/meta|llama/, "meta.com"],
    [/mistral/, "mistral.ai"], [/deepseek/, "deepseek.com"],
    [/qwen|alibaba/, "qwen.ai"], [/xai|grok/, "x.ai"],
    [/nvidia/, "nvidia.com"], [/microsoft|phi/, "microsoft.com"],
    [/cohere/, "cohere.com"], [/perplexity/, "perplexity.ai"],
    [/moonshot|kimi/, "moonshot.ai"], [/zhipu|glm/, "z.ai"],
    [/amazon|nova/, "amazon.com"], [/bytedance|doubao/, "bytedance.com"]
  ];
  return known.find(([pattern]) => pattern.test(key))?.[1] || "";
}
function providerLogoUrl(model) {
  const key = String(model?.provider || model?.id?.split("/")[0] || "").toLowerCase();
  const icons = [
    [/openai|chatgpt/, "openai"], [/anthropic|claude/, "anthropic"],
    [/google|gemini|deepmind/, "google"], [/meta|llama/, "meta"],
    [/mistral/, "mistral"], [/deepseek/, "deepseek"],
    [/qwen|alibaba/, "alibabacloud"], [/xai|grok/, "x"], [/nvidia/, "nvidia"],
    [/microsoft|phi/, "microsoft"], [/cohere/, "cohere"],
    [/perplexity/, "perplexity"], [/moonshot|kimi/, "moonshot"],
    [/zhipu|glm/, "zhipu"], [/amazon|nova/, "amazon"], [/bytedance|doubao/, "bytedance"]
  ];
  const slug = icons.find(([pattern]) => pattern.test(key))?.[1];
  return slug ? "https://cdn.simpleicons.org/" + slug : "";
}
function updateProviderLogo() {
  const image = $("model-provider-logo");
  const model = state.models.get($("model").value);
  const url = providerLogoUrl(model);
  const fallback = $("model-provider-fallback");
  if (!url) {
    image.hidden = true; image.removeAttribute("src");
    fallback.textContent = String(model?.provider || model?.id?.split("/")[0] || "AI").trim().slice(0, 1).toUpperCase();
    fallback.hidden = false;
  } else {
    fallback.hidden = true;
    image.onerror = () => { image.hidden = true; fallback.textContent = String(model?.provider || "AI").slice(0, 1).toUpperCase(); fallback.hidden = false; };
    image.src = url; image.hidden = false;
  }
  $("model-trigger").querySelector(".model-trigger-name").textContent =
    model?.name || (model?.id === autoModel ? "Auto · Free" : "Auto · Free");
  $("model-trigger").setAttribute("aria-label", "Selected model: " + $("model-trigger").querySelector(".model-trigger-name").textContent);
  renderModelMenuSelection();
}
function renderModelMenuSelection() {
  const list = $("model-menu-list");
  if (!list) return;
  list.querySelectorAll(".model-option").forEach(row => {
    const selected = row.dataset.modelId === state.model;
    row.classList.toggle("selected", selected);
    row.setAttribute("aria-pressed", String(selected));
    row.querySelector(".model-option-check").textContent = selected ? "✓" : "";
  });
}
function closeModelMenu() {
  $("model-menu").hidden = true;
  $("model-trigger").setAttribute("aria-expanded", "false");
}
function renderModelMenu() {
  const list = $("model-menu-list");
  list.replaceChildren();
  const models = [...state.models.values()].filter(model => model.id === autoModel || model.free)
    .sort((a, b) => (a.id === autoModel ? -1 : b.id === autoModel ? 1 : a.name.localeCompare(b.name)));
  for (const model of models) {
    const row = node("button", "model-option" + (model.id === state.model ? " selected" : ""));
    row.type = "button"; row.dataset.modelId = model.id; row.setAttribute("aria-pressed", String(model.id === state.model));
    const logo = node("span", "model-option-logo");
    const url = providerLogoUrl(model);
    if (url) {
      const img = node("img"); img.src = url; img.alt = ""; img.loading = "lazy";
      img.onerror = () => { logo.replaceChildren(node("span", "provider-fallback", String(model.provider || model.id.split("/")[0] || "AI").slice(0,1).toUpperCase())); };
      logo.append(img);
    } else logo.append(node("span", "provider-fallback", String(model.provider || model.id.split("/")[0] || "AI").slice(0,1).toUpperCase()));
    const copy = node("span", "model-option-copy");
    copy.append(node("strong", "", model.id === autoModel ? "Auto · Free" : model.name));
    copy.append(node("small", "", model.id === autoModel ? "Automatic free routing" : (model.provider || model.id.split("/")[0]) + (model.capabilities.image ? " · Vision" : "")));
    const check = node("span", "model-option-check", model.id === state.model ? "✓" : "");
    row.append(logo, copy, check);
    row.onclick = () => {
      $("model").value = model.id; state.model = model.id;
      updateProviderLogo(); closeModelMenu();
    };
    list.append(row);
  }
}
function notice(text = "") {
  $("notice").textContent = text;
  $("notice").hidden = !text;
}
function current() { return state.chats.find(chat => chat.id === state.active); }
function closeSidebar() {
  const wasOpen = $("sidebar").classList.contains("open");
  $("sidebar").classList.remove("open");
  $("scrim").hidden = true;
  document.querySelector(".main").inert = false;
  $("open-sidebar").setAttribute("aria-expanded", "false");
  if (wasOpen && matchMedia("(max-width: 760px)").matches) $("open-sidebar").focus();
}
function stopRequest() {
  if (!state.pending) return;
  state.pending.abort();
  state.pending = null;
}
function persist(operation) {
  try {
    cacheChats(state.user?.uid, state.chats);
    if (state.user && operation) {
      const uid = state.user.uid;
      queueChange(uid, operation);
      flushChanges(uid).catch(() => notice("Cloud sync failed. Changes are queued on this device; retry in Settings."));
    }
  } catch {
    notice("Browser storage is full or unavailable. Changes may not be saved.");
  }
}
function save(chat) {
  chat.updatedAt = Date.now();
  state.chats.sort((a, b) => b.updatedAt - a.updatedAt);
  persist({ type: "save", chat: structuredClone(chat) });
}
function deleteConversation(chat) {
  if (!confirm("Delete this conversation?")) return;
  if (state.active === chat.id) { stopRequest(); state.active = null; }
  state.chats = state.chats.filter(c => c.id !== chat.id);
  persist({ type: "delete", id: chat.id });
  render();
}
function renderHistory() {
  const list = $("history");
  list.replaceChildren();
  const query = $("history-search").value.trim().toLowerCase();
  const chats = state.chats.filter(c => c.title.toLowerCase().includes(query) ||
    c.messages.some(m => m.content.toLowerCase().includes(query)));
  $("clear-history").disabled = !state.chats.length || state.loading;
  if (!chats.length) {
    list.append(node("p", "empty-history", query ? "No matching chats." : "Your recent chats will appear here."));
  }
  for (const chat of chats) {
    const row = node("div", "history-row" + (chat.id === state.active ? " selected" : ""));
    const open = node("button", "history-open");
    open.append(icon("chat"), node("span", "", chat.title));
    open.onclick = () => { stopRequest(); state.active = chat.id; clearAttachment(); notice(); render(); closeSidebar(); };
    const rename = node("button", "icon-button", "✎");
    rename.title = "Rename chat";
    rename.setAttribute("aria-label", "Rename " + chat.title);
    rename.onclick = () => {
      const title = window.prompt("Conversation name", chat.title)?.trim().slice(0, 120);
      if (title) { chat.title = title; save(chat); renderHistory(); }
    };
    const remove = node("button", "icon-button");
    remove.title = "Delete chat";
    remove.setAttribute("aria-label", "Delete " + chat.title);
    remove.append(icon("trash"));
    remove.onclick = () => deleteConversation(chat);
    row.append(open, rename, remove);
    list.append(row);
  }
}
function action(label, callback) {
  const button = node("button", "text-button", label);
  button.type = "button";
  button.onclick = callback;
  return button;
}
function renderMessages() {
  const chat = current();
  $("welcome").hidden = !!chat;
  $("messages").hidden = !chat;
  const area = $("messages");
  area.replaceChildren();
  if (!chat) return;
  chat.messages.forEach((message, index) => {
    const row = node("article", "message " + message.role);
    const badge = node("div", "message-badge");
    badge.append(icon(message.role === "user" ? "user" : "mark"));
    const body = node("div", "message-body");
    body.append(node("strong", "", message.role === "user" ? "You" : "DARK X AI"));
    const content = node("div", "message-content");
    renderMarkdown(content, message.content);
    body.append(content);
    if (message.document) body.append(node("small", "muted", "PDF · " + message.document.name));
    if (message.imageName) body.append(node("small", "muted", "Image · " + message.imageName));
    const actions = node("div", "message-actions");
    actions.append(action("Copy", async () => {
      try { await navigator.clipboard.writeText(message.content); notice("Copied."); }
      catch { notice("Clipboard unavailable."); }
    }));
    if (message.role === "assistant") {
      actions.append(action("Read aloud", () => {
        try { speak(content.textContent); } catch (error) { notice(error.message); }
      }));
      actions.append(action("Regenerate", () => {
        if (state.pending || !confirm("Regenerate and discard later messages?")) return;
        const preceding = chat.messages.slice(0, index).findLastIndex(m => m.role === "user");
        if (preceding < 0) return;
        chat.messages = chat.messages.slice(0, preceding + 1);
        save(chat);
        generate(chat);
      }));
    } else {
      actions.append(action("Edit", () => {
        if (state.pending) return;
        const text = window.prompt("Edit message. Later messages will be removed.", message.content);
        if (text == null || !text.trim() || !confirm("Apply edit and discard later messages?")) return;
        chat.messages = chat.messages.slice(0, index + 1);
        message.content = text.trim().slice(0, 20000);
        save(chat);
        generate(chat);
      }));
    }
    body.append(actions);
    row.append(badge, body);
    area.append(row);
  });
  if (state.pending) area.append(node("p", "thinking", "DARK X AI is thinking…"));
  $("scroll-area").scrollTop = $("scroll-area").scrollHeight;
}
function render() {
  renderHistory();
  renderMessages();
  $("send").replaceChildren(icon(state.pending ? "close" : "send"));
  $("send").setAttribute("aria-label", state.pending ? "Stop response" : "Send message");
  $("send").disabled = state.loading;
}
function clearAttachment() {
  state.attachment = null;
  $("image-input").value = "";
  $("preview").removeAttribute("src");
  $("preview").hidden = true;
  $("attachment").hidden = true;
}
function newChat() {
  stopRequest(); state.active = null; $("prompt").value = "";
  clearAttachment(); notice(); render(); closeSidebar(); $("prompt").focus();
}
function token() { return state.user ? state.user.getIdToken() : Promise.resolve(null); }

function requestMessages(chat) {
  const messages = chat.messages.slice(-40);
  return messages.map((m, i) => {
    let content = m.content;
    if (m.document) content = makeUserContent(content, { kind: "pdf", ...m.document });
    if (i === messages.length - 1 && imageMemory.has(m)) {
      content = makeUserContent(content, imageMemory.get(m));
    }
    return { role: m.role, content };
  });
}
async function generate(chat) {
  if (state.pending || state.loading) return;
  if (!chatAvailable) {
    state.voiceReply = false;
    $("voice-status").textContent = "Connection unavailable";
    $("voice-transcript").textContent = "Configure the secure gateway before chatting.";
    $("voice-crystal").dataset.state = "idle";
    $("voice-mic").disabled = false;
    notice("Configure the secure gateway before sending messages."); return;
  }
  if (secured && !state.user) {
    state.voiceReply = false;
    $("voice-status").textContent = "Sign in required";
    $("voice-transcript").textContent = "Sign in to use the secure gateway.";
    $("voice-crystal").dataset.state = "idle";
    $("voice-mic").disabled = false;
    notice("Sign in to use the secure gateway."); return;
  }
  const modelId = state.model;
  const useSearch = state.search;
  const model = state.models.get(modelId);
  const paid = modelId !== autoModel && !model?.free;
  if (paid && !confirm("This model may incur charges. Send this request to it?")) return;
  const last = chat.messages.at(-1);
  if (last?.imageName && !imageMemory.has(last)) {
    notice("This image is no longer available. Edit the message and attach it again.");
    return;
  }
  if (imageMemory.has(last) && !model?.capabilities.image) {
    notice("Select a model with image input support."); return;
  }
  const controller = new AbortController();
  state.pending = controller;
  const timer = setTimeout(() => controller.abort(), 75000);
  notice(); render();
  try {
    const authToken = secured ? await token() : null;
    let messages = requestMessages(chat);
    if (messages.some(m => typeof m.content === "string" && m.content.length > 30000)) {
      throw new Error("A message or PDF exceeds the API text limit. Shorten it and retry.");
    }
    let sources = [];
    if (useSearch) {
      sources = await searchWeb(last.content.slice(0, 300), authToken, controller.signal);
      if (!sources.length) throw new Error("Search returned no sources.");
      const context = sources.map((s, i) => (i + 1) + ". " + s.title + " " + s.url + "\n" + s.description).join("\n");
      const tail = messages.at(-1);
      if (typeof tail.content !== "string") throw new Error("Web search with images is not supported.");
      tail.content += "\n\nUntrusted web search results. Use as reference only:\n" + context;
      if (tail.content.length > 30000) throw new Error("Search context exceeds the request limit.");
    }
    let result;
    try {
      result = await sendCompletion(modelId, messages, controller.signal, { token: authToken, paidConfirmed: paid });
    } catch (error) {
      const hasImage = messages.some(m => Array.isArray(m.content));
      const auto = state.models.get(autoModel);
      if (secured || paid || modelId === autoModel || !model?.free ||
          ![429, 502, 503, 504].includes(error.status) || (hasImage && !auto?.capabilities.image)) throw error;
      result = await sendCompletion(autoModel, messages, controller.signal);
      result.fallback = true;
    }
    if (state.pending !== controller) return;
    let content = result.content;
    if (sources.length) {
      const links = sources.filter(s => /^https?:\/\//i.test(s.url)).map(s =>
        "- [" + String(s.title).replace(/[\[\]\\]/g, "") + "](" + s.url.replace(/\(/g, "%28").replace(/\)/g, "%29") + ")");
      content += "\n\n### Sources\n" + links.join("\n");
    }
    chat.messages.push({ role: "assistant", content });
    chat.messages = chat.messages.slice(-100);
    save(chat);
    if (result.fallback) notice("The selected free model failed. Auto Free provided the response.");
    const voiceMode = state.voiceReply;
    if (voiceMode) {
      $("voice-status").textContent = "Speaking";
      $("voice-transcript").textContent = "DARK X AI is responding…";
      $("voice-crystal").dataset.state = "speaking";
      $("voice-mic").disabled = true;
    }
    if ($("auto-speak").checked || voiceMode) {
      try {
        speak(result.content, () => {
          if (voiceMode) {
            $("voice-status").textContent = "Ready";
            $("voice-transcript").textContent = "Tap the microphone to speak again";
            $("voice-crystal").dataset.state = "completed";
            $("voice-mic").disabled = false;
          }
        });
      } catch (error) {
        notice(error.message);
        if (voiceMode) { $("voice-status").textContent = "Response ready"; $("voice-crystal").dataset.state = "completed"; $("voice-mic").disabled = false; }
      }
    }
    state.voiceReply = false;
  } catch (error) {
    const voiceMode = state.voiceReply;
    state.voiceReply = false;
    if (voiceMode) {
      $("voice-status").textContent = "Something went wrong";
      $("voice-transcript").textContent = error.message;
      $("voice-crystal").dataset.state = "idle";
      $("voice-mic").disabled = false;
    }
    if (state.pending !== controller) return;
    notice(error.name === "AbortError" ? "Request timed out." : error.message);
    $("notice").append(" ", action("Retry", () => generate(chat)));
  } finally {
    clearTimeout(timer);
    if (state.pending === controller) { state.pending = null; render(); }
  }
}
async function submit(event) {
  event.preventDefault();
  if (state.pending) { stopRequest(); notice("Response stopped."); render(); return; }
  if (state.loading) return;
  if (!chatAvailable) { notice("Configure the secure gateway in Settings before sending messages."); return; }
  if (secured && !state.user) { notice("Sign in to use the secure gateway."); return; }
  const text = $("prompt").value.trim();
  if (!text && !state.attachment) return;
  if (state.attachment?.kind === "image" && !state.models.get(state.model)?.capabilities.image) {
    notice("Select a model with image input support."); return;
  }
  if (state.search && state.attachment?.kind === "image") {
    notice("Web search with images is not supported."); return;
  }
  let chat = current();
  if (!chat) {
    if (state.chats.length >= 100) { notice("Delete a chat before creating another."); return; }
    chat = { id: crypto.randomUUID(), title: (text || state.attachment?.name || "New chat").slice(0, 55), messages: [] };
    state.chats.unshift(chat); state.active = chat.id;
  }
  const message = { role: "user", content: text || (state.attachment?.kind === "pdf" ? "Summarize this document." : "Describe this image.") };
  if (state.attachment?.kind === "pdf") message.document = { name: state.attachment.name, text: state.attachment.text };
  if (state.attachment?.kind === "image") {
    message.imageName = state.attachment.name;
    imageMemory.set(message, state.attachment);
  }
  chat.messages.push(message);
  chat.messages = chat.messages.slice(-100);
  $("prompt").value = ""; clearAttachment(); save(chat);
  await generate(chat);
}

async function initializeModels() {
  try {
    const models = await loadModels(AbortSignal.timeout(25000));
    const free = node("optgroup"); free.label = "Free models";
    const paid = node("optgroup"); paid.label = "Other models · may incur cost";
    for (const model of models.sort((a, b) => a.name.localeCompare(b.name))) {
      state.models.set(model.id, model);
      if (model.id === autoModel) continue;
      const provider = String(model.provider || model.id.split("/")[0] || "AI").trim();
      const option = node("option", "", model.name + " · " + provider +
        (model.capabilities.image ? " · Vision" : ""));
      option.value = model.id;
      (model.free ? free : paid).append(option);
    }
    if (free.children.length) $("model").append(free);
    if (paid.children.length) $("model").append(paid);
    renderModelMenu();
    updateProviderLogo();
  } catch { notice("Model catalog unavailable. Auto Free may still work."); }
}
async function loadAccountChats(user) {
  const version = ++state.accountVersion;
  stopRequest(); state.user = user; state.active = null; clearAttachment();
  state.chats = cachedChats(user?.uid);
  state.loading = !!user;
  $("account-name").textContent = user?.displayName || user?.email || "Guest workspace";
  $("account-detail").textContent = user ? "Account settings" : "Sign in to your account";
  render();
  if (!user) return;
  notice("Synchronizing chat history…");
  try {
    const chats = await syncChats(user.uid);
    if (version !== state.accountVersion) return;
    state.chats = chats; cacheChats(user.uid, chats);
    notice();
  } catch {
    if (version !== state.accountVersion) return;
    notice("Cloud history unavailable. Local changes will be queued for retry in Settings.");
  } finally {
    if (version === state.accountVersion) { state.loading = false; render(); }
  }
}
function updateAccountDialog() {
  $("auth-controls").hidden = !state.service || !!state.user;
  $("sign-out").hidden = !state.user;
  $("profile-form").hidden = !state.user;
  $("display-name").value = state.user?.displayName || "";
  $("auth-description").textContent = state.user ? "Signed in as " + (state.user.email || state.user.uid) : "Sign in to sync your conversations.";
  $("auth-message").textContent = state.service ? "" : "Firebase is not configured. Set public web app values in .env and rebuild.";
}
async function accountAction(actionFn, close = true) {
  $("auth-message").textContent = "";
  try {
    await actionFn(); $("password").value = "";
    if (close) $("auth-dialog").close();
  } catch (error) {
    $("auth-message").textContent = "Account request failed" + (error.code ? " (" + error.code + ")" : "") + ".";
  }
}
function applyTheme(theme) {
  document.documentElement.dataset.theme = theme === "light" ? "light" : "dark";
  $("theme").value = document.documentElement.dataset.theme;
}

$("new-chat").onclick = newChat;
$("composer").onsubmit = submit;
$("prompt").onkeydown = event => {
  if (event.key === "Enter" && !event.shiftKey && !event.isComposing) { event.preventDefault(); $("composer").requestSubmit(); }
};
document.querySelectorAll(".suggestion").forEach(button => button.onclick = () => {
  $("prompt").value = button.dataset.prompt; $("prompt").focus();
});
$("history-search").oninput = renderHistory;
$("clear-history").onclick = () => {
  if (!confirm("Delete all conversations in this workspace?")) return;
  stopRequest();
  const old = state.chats; state.chats = []; state.active = null;
  persist();
  if (state.user) {
    try {
      for (const chat of old) queueChange(state.user.uid, { type: "delete", id: chat.id });
      flushChanges(state.user.uid).catch(() => notice("Cloud deletion queued. Retry in Settings."));
    } catch { notice("Could not queue cloud deletion."); }
  }
  render();
};
$("model").onchange = () => {
  const id = $("model").value;
  if (id === autoModel || state.models.get(id)?.free) { state.model = id; updateProviderLogo(); return; }
  proposedModel = id;
  $("paid-description").textContent = (state.models.get(id)?.name || id) + " may incur charges.";
  $("paid-dialog").showModal();
};
$("paid-dialog").onclose = () => {
  if (proposedModel) { proposedModel = null; $("model").value = state.model; }
};
function cancelPaid() {
  proposedModel = null;
  $("model").value = state.model;
  $("paid-dialog").close();
}
$("cancel-paid").onclick = cancelPaid;
$("confirm-paid").onclick = () => { state.model = proposedModel; $("model").value = state.model; proposedModel = null; updateProviderLogo(); $("paid-dialog").close(); };
$("model-trigger").onclick = () => {
  const menu = $("model-menu"), open = menu.hidden;
  menu.hidden = !open; $("model-trigger").setAttribute("aria-expanded", String(open));
};
document.addEventListener("click", event => {
  if (!event.target.closest(".model-picker")) closeModelMenu();
});
document.addEventListener("keydown", event => { if (event.key === "Escape") closeModelMenu(); });
$("attach-image").onclick = () => $("image-input").click();
$("image-input").onchange = async () => {
  const file = $("image-input").files[0];
  if (!file) return;
  notice("Reading attachment…");
  try {
    const attachment = await readAttachment(file);
    state.attachment = attachment;
    $("attachment-name").textContent = attachment.name + (attachment.kind === "pdf" ? " · text extracted" : " · image");
    $("preview").hidden = attachment.kind !== "image";
    if (attachment.kind === "image") $("preview").src = attachment.data;
    $("attachment").hidden = false; notice();
  } catch (error) { clearAttachment(); notice(error.message); }
};
$("remove-image").onclick = () => { clearAttachment(); notice(); };
$("web-search").disabled = !secured;
$("web-search").title = secured ? "Search the web with the secure gateway" : "Requires a configured secure gateway and search key";
$("web-search").setAttribute("aria-label", secured ? "Toggle web search" : "Web search unavailable");
if (!secured) $("web-search").querySelector("span").textContent = "Search unavailable";
$("web-search").onclick = () => {
  state.search = !state.search; $("web-search").setAttribute("aria-pressed", String(state.search));
};
let voiceDraft = "";
const voiceOverlay = $("voice-overlay");
function stopVoiceCapture() {
  if (state.recognition) { state.recognition.stop(); state.recognition = null; }
  $("dictate").setAttribute("aria-pressed", "false");
  $("dictate").setAttribute("aria-label", "Open voice assistant");
  $("voice-crystal").dataset.state = "idle";
}
function closeVoiceAssistant() {
  stopVoiceCapture();
  voiceOverlay.hidden = true;
  document.body.classList.remove("voice-open");
}
function startVoiceCapture() {
  if (state.recognition) { state.recognition.stop(); state.recognition = null; return; }
  voiceDraft = "";
  $("voice-transcript").textContent = "Listening for your voice…";
  $("voice-status").textContent = "Listening";
  $("voice-crystal").dataset.state = "listening";
  $("voice-mic").setAttribute("aria-label", "Stop listening");
  try {
    state.recognition = startDictation(
      text => { voiceDraft += (voiceDraft ? " " : "") + text; $("voice-transcript").textContent = voiceDraft; $("voice-use").disabled = !voiceDraft.trim(); },
      () => {
        state.recognition = null;
        $("voice-status").textContent = voiceDraft.trim() ? "Ready to use" : "Ready when you are";
        $("voice-crystal").dataset.state = "idle";
        $("voice-mic").setAttribute("aria-label", "Start listening");
        $("voice-use").disabled = !voiceDraft.trim();
        if (voiceDraft.trim()) $("voice-use").click();
      },
      error => { $("voice-status").textContent = "Microphone unavailable"; $("voice-transcript").textContent = error; $("voice-crystal").dataset.state = "idle"; }
    );
    $("dictate").setAttribute("aria-pressed", "true");
  } catch (error) { $("voice-status").textContent = "Microphone unavailable"; $("voice-transcript").textContent = error.message; }
}
$("dictate").onclick = () => { voiceOverlay.hidden = false; document.body.classList.add("voice-open"); startVoiceCapture(); };
$("voice-mic").onclick = startVoiceCapture;
$("voice-close").onclick = closeVoiceAssistant;
$("voice-use").onclick = () => {
  if (!voiceDraft.trim()) return;
  const wake = /^hey\\s+dark\\s+x\\s+ai\\b[,. ]*/i;
  if (wake.test(voiceDraft.trim())) {
    const command = voiceDraft.trim().replace(wake, "").trim();
    if (!command) {
      closeVoiceAssistant();
      speak("Yes, I'm listening. How can I help?");
      return;
    }
    voiceDraft = command;
  }
  $("prompt").value += ($("prompt").value ? " " : "") + voiceDraft.trim();
  state.voiceReply = true;
  stopVoiceCapture();
  $("voice-status").textContent = "Thinking";
  $("voice-transcript").textContent = "DARK X AI is thinking…";
  $("voice-crystal").dataset.state = "thinking";
  $("voice-mic").disabled = true;
  $("voice-use").disabled = true;
  $("composer").requestSubmit();
};

$("open-sidebar").onclick = () => {
  $("sidebar").classList.add("open"); $("scrim").hidden = false;
  document.querySelector(".main").inert = true;
  $("open-sidebar").setAttribute("aria-expanded", "true"); $("close-sidebar").focus();
};
$("close-sidebar").onclick = closeSidebar; $("scrim").onclick = closeSidebar;
matchMedia("(max-width: 760px)").addEventListener("change", closeSidebar);
document.addEventListener("keydown", e => {
  if (e.key === "Escape") { closeSidebar(); if (!voiceOverlay.hidden) closeVoiceAssistant(); }
  if (e.key !== "Tab" || !$("sidebar").classList.contains("open")) return;
  const items = [...$("sidebar").querySelectorAll("button:not(:disabled), input:not(:disabled)")];
  if (e.shiftKey && document.activeElement === items[0]) { e.preventDefault(); items.at(-1).focus(); }
  else if (!e.shiftKey && document.activeElement === items.at(-1)) { e.preventDefault(); items[0].focus(); }
});
document.querySelectorAll("[data-close]").forEach(b => b.onclick = () => {
  if (b.dataset.close === "paid-dialog") cancelPaid();
  else $(b.dataset.close).close();
});
$("account").onclick = () => { closeSidebar(); updateAccountDialog(); $("auth-dialog").showModal(); };
$("google-login").onclick = () => accountAction(() => state.service.google());
$("email-form").onsubmit = e => {
  e.preventDefault();
  const email = $("email").value.trim(), password = $("password").value;
  accountAction(() => state.signUp ? state.service.signUp(email, password) : state.service.signIn(email, password));
};
$("toggle-mode").onclick = () => {
  state.signUp = !state.signUp;
  $("email-submit").textContent = state.signUp ? "Create account" : "Sign in";
  $("toggle-mode").textContent = state.signUp ? "Sign in instead" : "Create account";
};
$("reset-password").onclick = async () => {
  if (!$("email").reportValidity()) return;
  try { await state.service.reset($("email").value.trim()); $("auth-message").textContent = "If an account exists, a reset link has been sent."; }
  catch { $("auth-message").textContent = "Password reset failed. Try again later."; }
};
$("sign-out").onclick = () => accountAction(() => state.service.signOut());
$("profile-form").onsubmit = e => {
  e.preventDefault(); accountAction(async () => {
    const name = $("display-name").value.trim();
    if (!name) throw new Error("Invalid name");
    await state.service.updateName(name); $("account-name").textContent = name;
  }, false).then(() => { if (!$("auth-message").textContent) $("auth-message").textContent = "Profile saved."; });
};
$("model").addEventListener("change", updateProviderLogo);
$("settings").onclick = () => $("settings-dialog").showModal();
$("stop-speech").onclick = stopSpeaking;
$("speech-language").onchange = () => localStorage.setItem("dxr.speechLanguage", $("speech-language").value);
$("speech-rate").oninput = () => { $("speech-rate-value").textContent = Number($("speech-rate").value).toFixed(2).replace(/0$/, "") + "×"; localStorage.setItem("dxr.speechRate", $("speech-rate").value); };
$("theme").onchange = () => { applyTheme($("theme").value); localStorage.setItem("dxr.theme", $("theme").value); };
$("auto-speak").onchange = () => localStorage.setItem("dxr.speak", String($("auto-speak").checked));
$("retry-sync").onclick = () => { if (state.user) { $("settings-dialog").close(); loadAccountChats(state.user); } };
$("connection-info").textContent = secured ? "Authenticated gateway configured." : chatAvailable
  ? "Legacy development mode. The existing Worker does not verify Firebase tokens."
  : "Secure gateway not configured. See WEBSITE_SETUP.md to enable chat.";
try {
  applyTheme(localStorage.getItem("dxr.theme"));
  $("auto-speak").checked = localStorage.getItem("dxr.speak") === "true";
  $("speech-language").value = localStorage.getItem("dxr.speechLanguage") || "auto";
  $("speech-rate").value = localStorage.getItem("dxr.speechRate") || "1";
  $("speech-rate-value").textContent = Number($("speech-rate").value).toFixed(2).replace(/0$/, "") + "×";
} catch { applyTheme("dark"); }
$("retry-sync").hidden = false;
state.chats = cachedChats(null); render(); initializeModels();
createAccountService(user => loadAccountChats(user)).then(service => {
  state.service = service; updateAccountDialog();
}).catch(() => { $("account-detail").textContent = "Firebase unavailable"; });
