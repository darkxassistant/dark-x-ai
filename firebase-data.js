let sdkPromise;
async function services() {
  if (!sdkPromise) sdkPromise = import("https://www.gstatic.com/firebasejs/12.0.0/firebase-firestore.js")
    .then(sdk => ({ sdk, db: sdk.getFirestore() }));
  return sdkPromise;
}

export async function listChats(uid) {
  const { sdk, db } = await services();
  const q = sdk.query(sdk.collection(db, "users", uid, "chats"),
    sdk.orderBy("updatedAt", "desc"), sdk.limit(100));
  const result = await sdk.getDocsFromServer(q);
  return result.docs.map(doc => ({ ...doc.data(), id: doc.id }));
}

export async function saveChat(uid, chat) {
  const { sdk, db } = await services();
  const data = {
    title: chat.title.slice(0, 120),
    updatedAt: chat.updatedAt,
    messages: chat.messages.slice(-100).map(m => ({
      role: m.role, content: m.content.slice(0, 30000),
      ...(m.document ? { document: { name: m.document.name.slice(0, 200), text: m.document.text.slice(0, 25000) } } : {}),
      ...(m.imageName ? { imageName: m.imageName.slice(0, 200) } : {})
    }))
  };
  if (new TextEncoder().encode(JSON.stringify(data)).length > 750000) {
    throw new Error("Conversation exceeds the cloud storage limit.");
  }
  await sdk.setDoc(sdk.doc(db, "users", uid, "chats", chat.id), data);
}

export async function deleteChat(uid, id) {
  const { sdk, db } = await services();
  await sdk.deleteDoc(sdk.doc(db, "users", uid, "chats", id));
}
