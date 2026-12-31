# DARK X AI development status

## Phase 2B staging configuration

- Configured public web identifiers for `dark-x-ai-staging-666`. The web API
  key is supplied through the ignored local environment or build settings.
  The local staging build was checked without printing the key.
- Firebase Console showed Google and Email/Password enabled, a Google web
  client ID present, and authorized domains `localhost`,
  `dark-x-ai-staging-666.firebaseapp.com`, and
  `dark-x-ai-staging-666.web.app`. Live sign-in was not tested.
- The Android debug application ID is `com.darkxassistant.dxr.staging`,
  verified from the built APK and Gradle configuration. Android Firebase
  registration and signing fingerprints remain to be verified.
- Prepared owner-only Firestore rules and a staging-only CLI project alias.
  Rules have not been published. The owner reported a Standard Firestore
  database in `asia-south1`; its deployed rules were not inspected.
- The updated Firestore rules passed local emulator assertions for owner,
  other-user, anonymous, and invalid writes. The Firebase CLI again reported
  its Windows shutdown error after the test script exited successfully.
- No production resources were changed. No deployment or merge was performed.
  See [STAGING_SETUP.md](STAGING_SETUP.md) for the remaining manual steps.

## Phase 2 historical verification

The repository was inspected at `080ded2` on `feature/website-mvp`. The
production Pages project, `dxr-api` Worker, and production Firebase project
were left unchanged. No staging service was deployed. See
[STAGING_SETUP.md](STAGING_SETUP.md) for the isolated setup procedure.

## Completed in source

| Area | Status |
| --- | --- |
| Website | Responsive chat, model selection, conversation management, attachments, voice controls, and account flows |
| Android | Native debug build uses the separate `com.darkxassistant.dxr.staging` application ID |
| Gateway | Firebase token verification, origin allowlist, rate limiting, validation, OpenRouter routing, optional search |
| Staging configuration | Production Firebase defaults removed from client and Worker configuration. Explicit staging project, origins, and rate-limit namespace required for a configured Worker |
| Local runtime | Direct Miniflare runner bypasses the Vite inspector WebSocket failure. Local HTTP health and unauthenticated rejection verified |
| Data | Owner-only Firestore rules and per-user history formats |

## Verification results

- Website unit tests and asset build passed. Desktop/mobile browser checks
  passed with mocked API responses, including image input, PDF text extraction,
  and mocked speech input and playback. Mocked Firebase sign-in, token
  forwarding, search, and history checks passed.
- Gateway unit tests, staging configuration guard tests, local `workerd`
  checks, and Cloudflare bundle builds passed. The build was also checked with
  synthetic staging settings.
- The local gateway fetched the live public OpenRouter catalog, returning
  398 text chat models and 15 classified as free at test time. Catalogs change.
- Firebase emulators passed email authentication, owner isolation, and a
  second-client read and update of the same conversation. The test script
  exited successfully. The Firebase CLI reported an unexpected error during
  Windows emulator shutdown and exited with code 2.
- Android debug assembly and unit tests passed. The debug APK is unconfigured
  for live Firebase and gateway access until staging settings are supplied.
- Website and gateway npm audits reported zero vulnerabilities.

## Phase 2B remaining work

- Firebase CLI authentication was unavailable during Phase 2. Console
  access verified the staging authentication providers and domains in Phase 2B.
  Live Firestore rules remain unverified and unpublished.
- No staging OpenRouter or Brave credentials were available. No live AI
  completion or search was tested. No staging Worker or website was deployed
  or verified.
- Live Google sign-in, physical-device speech, cross-device synchronization,
  and actual Android device behavior remain unverified. Emulator and browser
  doubles do not verify platform services.
- Image generation, server speech, streaming, and OCR remain unavailable.
  Paid models remain disabled by default.
- The existing production Worker still accepts unauthenticated chat. It was
  outside the scope of this staging work and remains unchanged.

## Next tasks

1. Register or verify the Android staging app and its signing fingerprints.
   Obtain its Firebase app ID and web OAuth client ID. Test live sign-in
   after the staging rules and gateway have been approved.
2. Supply the staging project ID, exact origins, and an unused Cloudflare
   rate-limit namespace. Set `OPENROUTER_API_KEY` and optionally
   `BRAVE_SEARCH_API_KEY` through protected Worker secret management.
3. Request explicit permission before deploying the isolated staging Worker
   or publishing staging Firestore rules. Configure the clients with the
   approved staging URL after deployment.
4. Test real free chat, optional search, rejected tokens, rate limits,
   cross-user isolation, web/Android history sync, attachments, and voice on
   physical devices. Record results before any release decision.
