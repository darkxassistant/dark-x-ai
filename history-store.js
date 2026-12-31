import { listChats, saveChat, deleteChat } from "./firebase-data.js";

const key = uid => "dxr.chats.v2." + (uid || "guest");
const queueKey = uid => "dxr.pending.v1." + uid;
const flushing = new Map();

function read(name) {
  try { return JSON.parse(localStorage.getItem(name) || "[]"); } catch { return []; }
}
function write(name, value) {
  localStorage.setItem(name, JSON.stringify(value));
}
export function validChats(data) {
  if (!Array.isArray(data)) return [];
  return data.filter(c => c && typeof c.id === "string" && typeof c.title === "string" &&
    Array.isArray(c.messages) && c.messages.every(m => m && ["user", "assistant"].includes(m.role) &&
      typeof m.content === "string")).slice(0, 100);
}
export function cachedChats(uid) {
  try {
    return validChats(localStorage.getItem(key(uid)) === null
      ? read("dxr.chats.v1." + (uid || "guest")) : read(key(uid)));
  } catch { return []; }
}
export function cacheChats(uid, chats) { write(key(uid), chats.slice(0, 100)); }

export function queueChange(uid, operation) {
  if (!uid) return;
  const queue = read(queueKey(uid));
  queue.push({ ...operation, opId: crypto.randomUUID() });
  write(queueKey(uid), queue);
}

// Persist the queue before sending. Failed writes remain available for retry.
export function flushChanges(uid) {
  if (!uid) return Promise.resolve();
  if (flushing.has(uid)) return flushing.get(uid);
  const promise = (async () => {
    while (true) {
      const item = read(queueKey(uid))[0];
      if (!item) return;
      if (item.type === "save") await saveChat(uid, item.chat);
      else if (item.type === "delete") await deleteChat(uid, item.id);
      else throw new Error("Invalid pending operation.");
      write(queueKey(uid), read(queueKey(uid)).filter(op => op.opId !== item.opId));
    }
  })().finally(() => flushing.delete(uid));
  flushing.set(uid, promise);
  return promise;
}

export async function syncChats(uid) {
  await flushChanges(uid);
  return validChats(await listChats(uid));
}
