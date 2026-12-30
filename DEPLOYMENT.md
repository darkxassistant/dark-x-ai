# Deployment preparation

## Status and boundaries

No deployment is performed by this repository change. The existing Pages
project `dark-x-ai` uses `main` for production. The existing Worker is
`dxr-api`. The new gateway configuration names a separate
`dxr-gateway-staging` Worker.

Do not merge to main, connect a new production source, alter production
settings, publish Firestore rules, or deploy without explicit approval.
Check whether GitHub pushes trigger automatic Pages preview builds before
changing hosting settings.

## Local verification

```sh
npm ci
npm test
npm run build
# For the mocked browser check, start with DXR_ALLOW_LEGACY_API=true
# in the local environment, then run this in a second terminal
npm run test:browser
cd backend
npm ci
npm test
npm run build
```

The browser check uses Chrome. Set `CHROME_PATH` to its executable if the
default Chrome channel is unavailable. Android instructions are in
[ANDROID_SETUP.md](ANDROID_SETUP.md).

The mocked authentication check requires a local build with dummy Firebase
values and `DXR_SECURE_API_BASE=https://gateway.test`. Run
`node qa/auth-check.cjs` against the local server. The Firebase emulator check
is `npm run test:firebase` and requires Java and the Firebase emulators.

## Prepare a separate staging environment

1. Create a separate Firebase development project and register the web and
   Android apps. Enable providers and create Firestore. Review and test
   `firestore.rules` before publishing them with owner approval.
2. In `backend/cloudflare.config.ts`, set the staging Firebase project ID,
   allowed origins, Worker name, and a unique rate-limit namespace ID for the
   account. Keep `ALLOW_PAID` false unless paid usage is explicitly approved.
3. Set the `OPENROUTER_API_KEY` Worker secret in the staging environment using
   Cloudflare's protected secret management interface. Never put it in a
   configuration file. For search, set `DXR_ENABLE_SEARCH=true` during the
   configuration build and configure the `BRAVE_SEARCH_API_KEY` secret.
4. For an optional custom provider, set `DXR_ENABLE_CUSTOM_PROVIDER=true`,
   `CUSTOM_PROVIDER_BASE_URL`, `CUSTOM_PROVIDER_NAME`, and
   `CUSTOM_MODEL_CATALOG` in the build environment. Configure the
   `CUSTOM_PROVIDER_API_KEY` secret separately.
5. Review the generated Worker configuration and build output. The Cloudflare
   CLI `cf` is pinned in `backend/package-lock.json`. Its local build uses the
   Vite Cloudflare plugin. No remote bindings are used for local builds.
6. After approval, deploy only the separate staging Worker using the
   documented Cloudflare CLI workflow for this project. Verify its health,
   authentication rejection, rate limits, model catalog, and chat with test
   accounts. Check the provider's spending limits.
7. Set `DXR_SECURE_API_BASE` to the approved staging URL. Build the website
   with the public Firebase settings. For a separately approved Pages preview,
   use `npm ci && npm run build` and output directory `dist`. Never point
   the existing production project at this branch without approval.
8. Verify web and Android sign-in, cross-user isolation, sync, attachment
   limits, search source links, voice permissions, and failure handling.

## Release gate

The new gateway, Firebase rules, and live authentication require staging
verification. The legacy Worker remains publicly callable. Coordinate any
replacement with the production owner and establish rollback and monitoring
before a release. Preserve the current Pages deployment until approval.

Use [STAGING_SETUP.md](STAGING_SETUP.md) for the current isolated settings and
local runtime commands.
