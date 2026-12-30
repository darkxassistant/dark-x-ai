import { firebaseConfig } from "./config.js";

// Load the Firebase SDK only after the project has been configured.
export async function createAccountService(onChange) {
  if (!firebaseConfig.apiKey || !firebaseConfig.authDomain ||
      !firebaseConfig.projectId || !firebaseConfig.appId) {
    return null;
  }
  const [appSdk, authSdk] = await Promise.all([
    import("https://www.gstatic.com/firebasejs/12.0.0/firebase-app.js"),
    import("https://www.gstatic.com/firebasejs/12.0.0/firebase-auth.js")
  ]);
  const app = appSdk.initializeApp(firebaseConfig);
  const auth = authSdk.getAuth(app);
  authSdk.onAuthStateChanged(auth, onChange);
  return {
    google: () => authSdk.signInWithPopup(auth, new authSdk.GoogleAuthProvider()),
    signIn: (email, password) => authSdk.signInWithEmailAndPassword(auth, email, password),
    signUp: (email, password) => authSdk.createUserWithEmailAndPassword(auth, email, password),
    reset: email => authSdk.sendPasswordResetEmail(auth, email),
    updateName: displayName => authSdk.updateProfile(auth.currentUser, { displayName }),
    signOut: () => authSdk.signOut(auth)
  };
}
