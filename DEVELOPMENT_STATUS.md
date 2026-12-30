# DARK X AI development status

## Phase 2 staging preparation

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

## Blocked or unverified

- Firebase CLI project listing failed because the CLI is not authenticated.
  No dedicated staging project, authorized domains, providers, or live rules
  have been configured.
- No staging OpenRouter or Brave credentials were available. No live AI
  completion or search was tested. No staging Worker or website URL exists.
- Live Google sign-in, physical-device speech, cross-device synchronization,
  and actual Android device behavior remain unverified. Emulator and browser
  doubles do not verify platform services.
- Image generation, server speech, streaming, and OCR remain unavailable.
  Paid models remain disabled by default.
- The existing production Worker still accepts unauthenticated chat. It was
  outside the scope of this staging work and remains unchanged.

## Next tasks

1. Authenticate Firebase CLI with an account authorized for a separate
   staging project. Enable Google and Email/Password, create Firestore,
   register web and Android apps, and set staging authorized domains and
   Android signing fingerprints.
2. Supply the staging project ID, exact origins, and an unused Cloudflare
   rate-limit namespace. Set `OPENROUTER_API_KEY` and optionally
   `BRAVE_SEARCH_API_KEY` through protected Worker secret management.
3. Deploy only the isolated staging Worker and publish rules to the staging
   Firebase project. Configure the clients with the staging URL and public
   Firebase app settings.
4. Test real free chat, optional search, rejected tokens, rate limits,
   cross-user isolation, web/Android history sync, attachments, and voice on
   physical devices. Record results before any release decision.
