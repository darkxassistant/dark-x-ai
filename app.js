import { loadModels, sendChat } from "./api.js";
import { createAccountService } from "./firebase-auth.js";

const $ = id => document.getElementById(id);
const autoModel = "openrouter/free";
const state = {
  user: null, chats: [], active: null, model: autoModel,
  pending: null, accountService: null, signUp: false, imageUrl: null
};
const modelMap = new Map();
let proposedModel = null;

function icon(name) {
  const ns = "http://www.w3.org/2000/svg";
  const svg = document.createElementNS(ns, "svg");
  const use = document.createElementNS(ns, "use");
  use.setAttribute("href", "#i-" + name);
  svg.append(use);
  svg.setAttribute("aria-hidden", "true");
  return svg;
}

function element(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text != null) node.textContent = text;
  return node;
}

function notice(message = "") {
  $("notice").textContent = message;
  $("notice").hidden = !message;
}

function storageKey() {
  return "dxr.chats.v1." + (state.user ? state.user.uid : "guest");
}

function readHistory() {
  try {
    const data = JSON.parse(localStorage.getItem(storageKey()) || "[]");
    return Array.isArray(data) ? data.filter(chat =>
      typeof chat.id === "string" && typeof chat.title === "string" &&
      Array.isArray(chat.messages) && chat.messages.every(m =>
        (m.role === "user" || m.role === "assistant") && typeof m.content === "string")
    ).slice(0, 40) : [];
  } catch {
    return [];
  }
}

function saveHistory() {
  try {
    localStorage.setItem(storageKey(), JSON.stringify(state.chats.slice(0, 40)));
  } catch {
    notice("Local history could not be saved. Check your browser storage settings.");
  }
}

function currentChat() {
  return state.chats.find(chat => chat.id === state.active);
}

function renderHistory() {
  const nav = $("history");
  nav.replaceChildren();
  $("clear-history").disabled = !state.chats.length;
  if (!state.chats.length) {
    nav.append(element("p", "empty-history", "Your recent chats will appear here."));
    return;
  }
  for (const chat of state.chats) {
    const row = element("div", "history-row" + (chat.id === state.active ? " selected" : ""));
    const open = element("button", "history-open");
    open.append(icon("chat"), element("span", "", chat.title));
    open.addEventListener("click", () => {
      stopRequest();
      state.active = chat.id;
      notice();
      render();
      closeSidebar();
    });
    const remove = element("button", "icon-button");
    remove.title = "Delete chat";
    remove.setAttribute("aria-label", "Delete " + chat.title);
    remove.append(icon("trash"));
    remove.addEventListener("click", () => {
      if (!confirm("Delete this local chat?")) return;
      if (state.active === chat.id) stopRequest();
      state.chats = state.chats.filter(item => item.id !== chat.id);
      if (state.active === chat.id) state.active = null;
      saveHistory();
      render();
    });
    row.append(open, remove);
    nav.append(row);
  }
}

// Render text without interpreting model output as HTML.
function appendInline(parent, text) {
  const parts = text.split(/(\*\*[^*\n]+\*\*|`[^`\n]+`)/g);
  for (const part of parts) {
    if (part.startsWith("**") && part.endsWith("**") && part.length > 4) {
      parent.append(element("strong", "", part.slice(2, -2)));
    } else if (part.startsWith("`") && part.endsWith("`") && part.length > 2) {
      parent.append(element("code", "", part.slice(1, -1)));
    } else {
      parent.append(document.createTextNode(part));
    }
  }
}

function renderContent(content, text) {
  const fence = String.fromCharCode(96).repeat(3);
  const parts = text.split(fence);
  parts.forEach((part, index) => {
    if (index % 2 === 0) {
      const block = element("div");
      appendInline(block, part);
      content.append(block);
    } else {
      const newline = part.indexOf("\n");
      const language = newline >= 0 ? part.slice(0, newline).trim() : "";
      const code = newline >= 0 ? part.slice(newline + 1) : part;
      const pre = element("pre");
      if (language) pre.append(element("small", "code-language", language));
      pre.append(element("code", "", code));
      const copy = element("button", "text-button copy-button", "Copy code");
      copy.type = "button";
      copy.addEventListener("click", async () => {
        try {
          await navigator.clipboard.writeText(code);
          copy.textContent = "Copied";
        } catch {
          copy.textContent = "Copy unavailable";
        }
      });
      content.append(pre, copy);
    }
  });
}

function renderMessages() {
  const chat = currentChat();
  const container = $("messages");
  $("welcome").hidden = !!chat;
  container.hidden = !chat;
  container.replaceChildren();
  if (!chat) return;
  for (const message of chat.messages) {
    const row = element("article", "message " + message.role);
    const badge = element("div", "message-badge");
    badge.append(icon(message.role === "user" ? "user" : "mark"));
    const body = element("div", "message-body");
    body.append(element("strong", "", message.role === "user" ? "You" : "DARK X AI"));
    const content = element("div", "message-content");
    renderContent(content, message.content);
    body.append(content);
    row.append(badge, body);
    container.append(row);
  }
  if (state.pending) container.append(element("p", "thinking", "DARK X AI is thinking…"));
  $("scroll-area").scrollTop = $("scroll-area").scrollHeight;
}

function render() {
  renderHistory();
  renderMessages();
  $("send").replaceChildren(icon(state.pending ? "close" : "send"));
  $("send").setAttribute("aria-label", state.pending ? "Stop response" : "Send message");
}

function stopRequest() {
  if (!state.pending) return;
  const request = state.pending;
  state.pending = null;
  request.controller.abort();
}

function newChat() {
  stopRequest();
  state.active = null;
  $("prompt").value = "";
  clearImage();
  notice();
  render();
  closeSidebar();
  $("prompt").focus();
}

async function submitMessage(event) {
  event.preventDefault();
  if (state.pending) {
    stopRequest();
    notice("Response stopped.");
    render();
    return;
  }
  const text = $("prompt").value.trim();
  if (!text) return;
  if (state.imageUrl) {
    notice("Image sending is not supported by the verified API. Remove the preview to send your text.");
    return;
  }
  let chat = currentChat();
  if (!chat) {
    chat = { id: crypto.randomUUID(), title: text.slice(0, 55), messages: [] };
    state.chats.unshift(chat);
    state.chats = state.chats.slice(0, 40);
    state.active = chat.id;
  }
  chat.messages.push({ role: "user", content: text });
  chat.messages = chat.messages.slice(-100);
  $("prompt").value = "";
  notice();
  saveHistory();
  const request = { controller: new AbortController() };
  state.pending = request;
  const timeout = setTimeout(() => request.controller.abort(), 90000);
  render();
  try {
    const reply = await sendChat(state.model, chat.messages.slice(-40), request.controller.signal);
    if (state.pending !== request) return;
    chat.messages.push({ role: "assistant", content: reply });
    saveHistory();
  } catch (error) {
    if (state.pending !== request) return;
    notice(error.name === "AbortError" ? "The request timed out. Try again." :
      (error.message || "Could not reach the API. Try again."));
    const retry = element("button", "text-button", "Retry response");
    retry.type = "button";
    retry.addEventListener("click", () => retryResponse(chat));
    $("notice").append(" ", retry);
  } finally {
    clearTimeout(timeout);
    if (state.pending === request) {
      state.pending = null;
      render();
    }
  }
}

async function retryResponse(chat) {
  if (state.pending || currentChat() !== chat) return;
  const request = { controller: new AbortController() };
  state.pending = request;
  const timeout = setTimeout(() => request.controller.abort(), 90000);
  notice();
  render();
  try {
    const reply = await sendChat(state.model, chat.messages.slice(-40), request.controller.signal);
    if (state.pending !== request) return;
    chat.messages.push({ role: "assistant", content: reply });
    saveHistory();
  } catch (error) {
    if (state.pending === request) notice(error.name === "AbortError" ? "Request timed out." : error.message);
  } finally {
    clearTimeout(timeout);
    if (state.pending === request) {
      state.pending = null;
      render();
    }
  }
}

async function initializeModels() {
  try {
    const models = await loadModels(AbortSignal.timeout(20000));
    const free = document.createElement("optgroup");
    const paid = document.createElement("optgroup");
    free.label = "Free models";
    paid.label = "Other models · may incur cost";
    models.sort((a, b) => a.name.localeCompare(b.name));
    for (const model of models) {
      if (model.id === autoModel || modelMap.has(model.id)) continue;
      modelMap.set(model.id, model);
      const option = element("option", "", model.name);
      option.value = model.id;
      (model.free ? free : paid).append(option);
    }
    if (free.children.length) $("model").append(free);
    if (paid.children.length) $("model").append(paid);
  } catch {
    notice("Model catalog unavailable. Auto · Free remains selected.");
  }
}

function clearImage() {
  if (state.imageUrl) URL.revokeObjectURL(state.imageUrl);
  state.imageUrl = null;
  $("image-input").value = "";
  $("preview").removeAttribute("src");
  $("attachment").hidden = true;
}

function closeSidebar() {
  $("sidebar").classList.remove("open");
  $("scrim").hidden = true;
  $("open-sidebar").setAttribute("aria-expanded", "false");
}

function openSidebar() {
  $("sidebar").classList.add("open");
  $("scrim").hidden = false;
  $("open-sidebar").setAttribute("aria-expanded", "true");
  $("close-sidebar").focus();
}

function updateAccount(user) {
  if ((state.user?.uid || null) !== (user?.uid || null)) {
    stopRequest();
    state.user = user;
    state.chats = readHistory();
    state.active = null;
    clearImage();
    notice();
    render();
  } else {
    state.user = user;
  }
  $("account-name").textContent = user ? (user.displayName || user.email || "Signed in") : "Guest workspace";
  $("account-detail").textContent = user ? "Account settings" : "Sign in to your account";
  updateAuthDialog();
}

function updateAuthDialog() {
  const signedIn = !!state.user;
  $("auth-controls").hidden = !state.accountService || signedIn;
  $("sign-out").hidden = !signedIn;
  $("auth-description").textContent = signedIn
    ? "Signed in as " + (state.user.email || state.user.displayName || "your account") + ". Chat history is stored on this device."
    : "Sign in with Firebase to use your account on this device.";
  if (!state.accountService && !signedIn) {
    $("auth-message").textContent = "Firebase is not configured. Add the public web app settings in config.js to enable sign-in.";
  }
}

function authError(error) {
  const code = error?.code || "";
  const messages = {
    "auth/invalid-credential": "Email or password is incorrect.",
    "auth/email-already-in-use": "This email already has an account.",
    "auth/weak-password": "Choose a stronger password.",
    "auth/popup-closed-by-user": "The Google sign-in window was closed.",
    "auth/unauthorized-domain": "This domain is not authorized in Firebase.",
    "auth/too-many-requests": "Too many attempts. Try again later.",
    "auth/network-request-failed": "Network error. Check your connection."
  };
  $("auth-message").textContent = messages[code] || "Account request failed. Check your Firebase settings and try again.";
}

async function authAction(action) {
  $("auth-message").textContent = "";
  try {
    await action();
    $("password").value = "";
    if ($("auth-dialog").open) $("auth-dialog").close();
  } catch (error) {
    authError(error);
  }
}

$("new-chat").addEventListener("click", newChat);
$("composer").addEventListener("submit", submitMessage);
$("prompt").addEventListener("keydown", event => {
  if (event.key === "Enter" && !event.shiftKey && !event.isComposing) {
    event.preventDefault();
    $("composer").requestSubmit();
  }
});
document.querySelectorAll(".suggestion").forEach(button => {
  button.addEventListener("click", () => {
    $("prompt").value = button.dataset.prompt;
    $("prompt").focus();
  });
});
$("clear-history").addEventListener("click", () => {
  if (!state.chats.length || !confirm("Clear all chats stored for this workspace on this device?")) return;
  stopRequest();
  state.chats = [];
  state.active = null;
  saveHistory();
  notice();
  render();
});
$("model").addEventListener("change", () => {
  const id = $("model").value;
  if (id === autoModel || modelMap.get(id)?.free) {
    state.model = id;
    return;
  }
  proposedModel = id;
  $("paid-description").textContent = (modelMap.get(id)?.name || id) + " may incur provider charges. Continue only if you intend to use it.";
  $("paid-dialog").showModal();
});
function cancelPaid() {
  proposedModel = null;
  $("model").value = state.model;
  $("paid-dialog").close();
}
$("cancel-paid").addEventListener("click", cancelPaid);
$("paid-dialog").addEventListener("close", () => {
  if (proposedModel) {
    proposedModel = null;
    $("model").value = state.model;
  }
});
$("confirm-paid").addEventListener("click", () => {
  if (proposedModel) state.model = proposedModel;
  proposedModel = null;
  $("paid-dialog").close();
});
$("attach-image").addEventListener("click", () => $("image-input").click());
$("image-input").addEventListener("change", () => {
  const file = $("image-input").files[0];
  if (!file) return;
  if (!["image/png", "image/jpeg", "image/webp"].includes(file.type) || file.size > 5 * 1024 * 1024) {
    clearImage();
    notice("Choose a PNG, JPEG, or WebP image up to 5 MB.");
    return;
  }
  if (state.imageUrl) URL.revokeObjectURL(state.imageUrl);
  state.imageUrl = URL.createObjectURL(file);
  $("preview").src = state.imageUrl;
  $("attachment-name").textContent = file.name + " · Preview only, not sent";
  $("attachment").hidden = false;
  notice();
});
$("remove-image").addEventListener("click", () => { clearImage(); notice(); });
$("open-sidebar").addEventListener("click", openSidebar);
$("close-sidebar").addEventListener("click", closeSidebar);
$("scrim").addEventListener("click", closeSidebar);
document.addEventListener("keydown", event => { if (event.key === "Escape") closeSidebar(); });
document.querySelectorAll("[data-close]").forEach(button => {
  button.addEventListener("click", () => $(button.dataset.close).close());
});
$("account").addEventListener("click", () => {
  closeSidebar();
  $("auth-message").textContent = "";
  updateAuthDialog();
  $("auth-dialog").showModal();
});
$("google-login").addEventListener("click", () => authAction(() => state.accountService.google()));
$("email-form").addEventListener("submit", event => {
  event.preventDefault();
  const email = $("email").value.trim();
  const password = $("password").value;
  authAction(() => state.signUp ? state.accountService.signUp(email, password) : state.accountService.signIn(email, password));
});
$("toggle-mode").addEventListener("click", () => {
  state.signUp = !state.signUp;
  $("email-submit").textContent = state.signUp ? "Create account" : "Sign in";
  $("toggle-mode").textContent = state.signUp ? "Already have an account? Sign in" : "Create account";
  $("password").autocomplete = state.signUp ? "new-password" : "current-password";
});
$("reset-password").addEventListener("click", async () => {
  const email = $("email").value.trim();
  if (!email || !$("email").checkValidity()) {
    $("auth-message").textContent = "Enter a valid email address first.";
    $("email").focus();
    return;
  }
  try {
    await state.accountService.reset(email);
    $("auth-message").textContent = "If an account exists for this email, a reset link has been sent.";
  } catch (error) { authError(error); }
});
$("sign-out").addEventListener("click", () => authAction(() => state.accountService.signOut()));

state.chats = readHistory();
render();
initializeModels();
createAccountService(updateAccount).then(service => {
  state.accountService = service;
  updateAuthDialog();
}).catch(() => {
  $("account-detail").textContent = "Firebase connection unavailable";
  $("auth-message").textContent = "Could not load Firebase. Check your configuration and network.";
});
