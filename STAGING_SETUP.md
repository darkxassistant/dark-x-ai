# Isolated staging setup

The staging Firebase project is `dark-x-ai-staging-666`. The Firebase Console
showed Google and Email/Password enabled, a Google web client ID present, and
these authorized domains

- `localhost`
- `dark-x-ai-staging-666.firebaseapp.com`
- `dark-x-ai-staging-666.web.app`

The console check did not perform a sign-in. The staging Firestore database in
`asia-south1` was reported by the project owner. The deployed rules have not
been inspected or changed.

## Web

The source defaults contain the public staging app identifiers. Supply the
Firebase web API key through `DXR_FIREBASE_API_KEY` in an ignored local
`.env` or the build environment. Copy `.env.example` for the remaining
settings. Firebase web API keys are included in browser builds by design.
Restrict the key appropriately in Google Cloud and never use provider secrets
in client configuration.

Run `npm ci`, `npm test`, and `npm start`. Use
`http://localhost:8080` for Google sign-in. The separate gateway URL must be
set in `DXR_SECURE_API_BASE` before authenticated chat can work. A hosted
staging hostname must be added to authorized domains if it is not already
listed. No hosting or gateway deployment is performed here.

## Android

Register the Android app as `com.darkxassistant.dxr.staging` in the staging
Firebase project. This is the debug variant's application ID, verified from
the built APK. The release variant uses a different ID and is outside this
staging setup.

Register SHA-1 and SHA-256 fingerprints for the actual debug signing key with
`gradlew.bat signingReport` from `android/`. Download the staging
`google-services.json` after registration if needed. The current app initializes
Firebase manually and does not require that file or the Google Services
Gradle plugin. Copy the Android app ID, public API key, project ID, and web
OAuth client ID into the ignored `android/local.properties` as described in
[ANDROID_SETUP.md](ANDROID_SETUP.md). Use the web OAuth client ID for
`DXR_FIREBASE_WEB_CLIENT_ID`. Supply the approved staging gateway URL.

## Firestore rules

`firestore.rules` permits chat access only to the authenticated owner and
denies all other document paths. The local emulator tests exercise owner,
other-user, anonymous and invalid-write cases. `.firebaserc` defines only the
explicit `staging` alias. Rules are prepared in source and have not been
published. Review them and obtain permission before publishing to the staging
project only. Confirm the project ID before any operation.

## Gateway

The separate `dxr-gateway-staging` configuration requires
`DXR_STAGING_FIREBASE_PROJECT_ID`, `DXR_STAGING_ALLOWED_ORIGINS`, and an
unused numeric `DXR_STAGING_RATE_LIMIT_NAMESPACE`. Use the staging project
ID and exact approved origins. Set `OPENROUTER_API_KEY` through the Worker
secret interface. Search additionally requires `DXR_ENABLE_SEARCH=true` and
the `BRAVE_SEARCH_API_KEY` secret. Paid models remain disabled.

Run `npm ci`, `npm test`, `npm run test:runtime`, and `npm run build` in
`backend/` for local checks. Any staging deployment requires explicit
permission. Keep the production Pages project, Worker, and Firebase project
unchanged.
