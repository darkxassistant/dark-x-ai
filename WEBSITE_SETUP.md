# Website setup

## Local development

Install Node.js 22.19 or newer. From the repository root, run

```sh
npm ci
npm test
npm start
```

Open `http://localhost:8080`. The start command builds the website and runs a
loopback-only static server. Run `npm run build` to create `dist/` for Pages.

## Configure Firebase

1. Register a web app in a separate staging Firebase project. Never use the
   production project for these tests.
2. Enable Google and Email/Password in Authentication.
3. Add the development hostname and intended website domain to Authentication
   authorized domains.
4. Copy `.env.example` to `.env` and fill in the public web API key from
   Firebase Console. The staging project ID and auth domain must match that app.
5. Create a Firestore database and review `firestore.rules` with the project
   owner before applying them to the intended environment.
6. Set `DXR_SECURE_API_BASE` to the HTTPS URL of an approved isolated gateway.
   Rebuild after changing the configuration.

Firebase web API keys identify a client project. They are included in the
browser build when configured. Restrict them appropriately in Google Cloud.
Never put OpenRouter keys, service-account keys, or private credentials in
`.env` or the browser build.

## Behavior

- Auto Free selects `openrouter/free`. The model picker shows provider,
  pricing classification, and image capability based on catalog metadata.
- Chat requires the secure gateway by default. For local development only,
  `DXR_ALLOW_LEGACY_API=true` opts into the existing unauthenticated Worker.
  Never enable this option for a public build.
- The secure gateway enables authenticated chat and optional web search.
- PNG, JPEG, and WebP images are limited to 4 MB. PDFs are limited to 8 MB,
  30 pages, and 25,000 extracted characters. Scanned PDFs require OCR, which
  is not integrated.
- Voice input and playback depend on browser and operating-system support.
- Signed-in chats sync to Firestore. Local copies and queued changes remain in
  the browser profile. Guest chats stay on the device. Images are sent for
  the current request and are not stored in history. PDF text is stored with
  the conversation.
- Use the sidebar to search, rename, or delete chats. Message controls support
  editing, copying, and regenerating. Settings include theme and speech.

The build copies only the public files listed in `build.mjs`. Keep `.env`
local and do not commit it.
