# Android setup

## Requirements

Install Android Studio, JDK 17, Android SDK Platform 35, and Build Tools 35.
The debug app package is `com.darkxassistant.dxr.staging`. Open the `android/` directory in
Android Studio and allow Gradle to sync.

## Firebase and gateway

1. Register an Android app with package `com.darkxassistant.dxr.staging` in the
   separate staging Firebase project. Register the development signing certificate SHA-1 and
   SHA-256 for Google sign-in.
2. Enable Google and Email/Password Authentication and create Firestore.
3. Copy the public Android app settings and the web OAuth client ID into
   `android/local.properties`. Keep that file untracked.

```properties
sdk.dir=C:/path/to/Android/Sdk
DXR_FIREBASE_API_KEY=
DXR_FIREBASE_ANDROID_APP_ID=
DXR_FIREBASE_PROJECT_ID=your-staging-project-id
DXR_FIREBASE_WEB_CLIENT_ID=
DXR_SECURE_API_BASE=https://your-approved-staging-gateway.workers.dev
```

Use the **Android app ID** for `DXR_FIREBASE_ANDROID_APP_ID`. The OAuth client
ID for Google sign-in is the web application client ID. These settings can also
be supplied as environment variables during the build. Never include provider
keys, service-account credentials, or signing keystores in source control.
The current manual Firebase initialization does not require
`google-services.json`. If you download it from the staging project, keep it
local and use its Android app settings to populate the values above.

4. Review and publish the owner-only Firestore rules to the approved Firebase
   environment when authorized.
5. Configure an isolated secure gateway for the same Firebase project. The app
   requires HTTPS and sends a Firebase ID token to protected gateway routes.

The app shows a setup message when configuration is missing. It does not
silently send requests to the legacy public Worker.

For a built staging APK, open **Model → Gateway settings** or
**Settings → Staging gateway**. Enter the approved HTTPS URL of the
`dxr-gateway-staging` Worker, then review and save it. The app accepts only
the named `workers.dev` staging hostname and sends Firebase ID tokens to the
confirmed gateway for protected requests. The model catalog is fetched from
`/api/models` without a token. Select a free model from the searchable list.
The same URL can be supplied at build time with `DXR_SECURE_API_BASE`.
No staging Worker URL is inferred or created by the app.

## Build and test

From `android/` on Windows, run

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

On macOS or Linux, use `./gradlew testDebugUnitTest assembleDebug`.
The debug APK is in `app/build/outputs/apk/debug/`. Test Google sign-in, email
registration, password reset, chat, search, PDF and image attachments, and voice
on a device or emulator with Google Play services. Device sign-in and live
provider calls require an approved test project and gateway.

## Limits

Images are limited to 4 MB and are sent only for the current request. PDFs
are limited to 8 MB, 30 pages, and 25,000 extracted characters. Scanned PDFs
require OCR, which is unavailable. Speech recognition depends on an installed
device service. Web search requires the gateway's Brave Search key.
