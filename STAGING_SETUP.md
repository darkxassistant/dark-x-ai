# Isolated staging setup

No staging services have been provisioned by this change. Use a new Firebase
project and the separate `dxr-gateway-staging` Worker. Keep the production Pages
project, `dxr-api` Worker, and production Firebase project unchanged.

## Firebase

1. Sign in to Firebase Console with an account authorized to create a project,
   or provide an existing dedicated staging project and access to it.
2. Enable Google and Email/Password Authentication, create Firestore, and add
   only the approved staging website hostname and local development hosts to
   Authentication authorized domains.
3. Register a web app and an Android app with package
   `com.darkxassistant.dxr.staging`. Register the debug signing SHA-1 and
   SHA-256 for Google sign-in. Obtain the web OAuth client ID for Android.
4. Review and publish `firestore.rules` to the staging project only. Confirm
   the selected project before any command or console action.
5. Put public web settings in an ignored `.env` and Android settings in
   `android/local.properties` as described in the setup guides. Never put
   provider secrets in either client.

## Cloudflare

Set these non-secret environment variables in the build environment before
building the Worker.

```text
DXR_STAGING_FIREBASE_PROJECT_ID=your-staging-project-id
DXR_STAGING_ALLOWED_ORIGINS=https://your-staging-site.example,http://localhost:8080
DXR_STAGING_RATE_LIMIT_NAMESPACE=your-unique-numeric-namespace
```

Choose a rate-limit namespace unused by other bindings in the account. The
configuration rejects the known production Firebase project and production
Pages origin. Review all values and the generated configuration before
deployment. Paid models remain disabled.

Set `OPENROUTER_API_KEY` as a secret on the staging Worker using Cloudflare's
protected secret interface. For search, set `DXR_ENABLE_SEARCH=true` when
building and add the staging `BRAVE_SEARCH_API_KEY` secret. Use separate
staging credentials with provider spending limits. Do not share secret values
in chat or commit them.

After the staging Firebase project and credentials are available, deploy only
the separately named staging Worker through the project's Cloudflare CLI
workflow. Record its actual URL and set `DXR_SECURE_API_BASE` in the clients.
Use a separately hosted staging website or the local website. Never attach
this branch to the production Pages project.

## Local runtime and verification

From `backend/`, run `npm ci`, `npm test`, `npm run test:runtime`, and
`npm run build`. The direct Miniflare runner avoids the local Vite inspector
WebSocket issue. Run `npm run dev:local` for a loopback gateway on port 8787.
It loads the staging variables and optional secrets from an ignored
`backend/.dev.vars` or the process environment. Without a staging project ID
authenticated requests fail closed. Restart after source or settings changes.

Use two test accounts and a web and Android client to verify isolation,
cross-device history, Google/email sign-in, free chat, search, attachments,
and voice. Check rate limiting and rejected tokens. Device speech and Google
sign-in require real platform services. Emulator and mock checks do not verify
those live services.
