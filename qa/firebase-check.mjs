import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";

// Refuse to run against real services.
const authHost = process.env.FIREBASE_AUTH_EMULATOR_HOST;
const firestoreHost = process.env.FIRESTORE_EMULATOR_HOST;
for (const host of [authHost, firestoreHost]) {
  if (!host || !/^(127\.0\.0\.1|localhost):\d+$/.test(host)) {
    throw new Error("Run this check through the local Firebase emulators.");
  }
}

async function authRequest(action, data) {
  const response = await fetch(
    `http://${authHost}/identitytoolkit.googleapis.com/v1/accounts:${action}?key=emulator-only`,
    { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(data) }
  );
  const result = await response.json();
  assert.equal(response.status, 200, JSON.stringify(result));
  return result;
}

const email = `${randomUUID()}@example.com`;
const password = "test-password-123";
const owner = await authRequest("signUp", { email, password, returnSecureToken: true });
const login = await authRequest("signInWithPassword", { email, password, returnSecureToken: true });
await authRequest("sendOobCode", { requestType: "PASSWORD_RESET", email });
const other = await authRequest("signUp", {
  email: `${randomUUID()}@example.com`, password, returnSecureToken: true
});
assert.equal(login.localId, owner.localId);

const url = `http://${firestoreHost}/v1/projects/demo-dxr/databases/(default)/documents/users/${owner.localId}/chats/chat1`;
const fields = {
  title: { stringValue: "Test" },
  updatedAt: { integerValue: String(Date.now()) },
  messages: { arrayValue: { values: [{ mapValue: { fields: {
    role: { stringValue: "user" }, content: { stringValue: "Hello" }
  } } }] } }
};
async function documentRequest(method, token, data) {
  const headers = { "Content-Type": "application/json" };
  if (token) headers.Authorization = `Bearer ${token}`;
  return fetch(url, { method, headers, ...(data ? { body: JSON.stringify({ fields: data }) } : {}) });
}
assert.equal((await documentRequest("PATCH", login.idToken, fields)).status, 200);
assert.equal((await documentRequest("GET", login.idToken)).status, 200);
// A second signed-in client can read the same conversation and update it.
const secondClient = await authRequest("signInWithPassword", { email, password, returnSecureToken: true });
const remote = await documentRequest("GET", secondClient.idToken);
assert.equal(remote.status, 200);
assert.equal((await remote.json()).fields.title.stringValue, "Test");
assert.equal((await documentRequest("PATCH", secondClient.idToken, {
  ...fields, title: { stringValue: "Updated on second client" }
})).status, 200);
const refreshed = await documentRequest("GET", login.idToken);
assert.equal((await refreshed.json()).fields.title.stringValue, "Updated on second client");
assert.equal((await documentRequest("GET", other.idToken)).status, 403);
assert.equal((await documentRequest("PATCH", other.idToken, fields)).status, 403);
assert.equal((await documentRequest("GET")).status, 403);
assert.equal((await documentRequest("PATCH", undefined, fields)).status, 403);
assert.equal((await documentRequest("PATCH", login.idToken, {
  ...fields, title: { stringValue: "" }
})).status, 403);
assert.equal((await documentRequest("PATCH", login.idToken, {
  ...fields, public: { booleanValue: true }
})).status, 403);
assert.equal((await documentRequest("PATCH", login.idToken, {
  ...fields, updatedAt: { integerValue: "-1" }
})).status, 403);
console.log("Local Firebase email authentication and Firestore ownership checks passed.");
