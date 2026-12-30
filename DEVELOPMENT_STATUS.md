# DARK X AI development status

## Repository and production

The existing website and `dxr-api` Worker were inspected without changing
their production configuration. The existing Worker serves models and chat,
including image messages, and accepts chat without Firebase authentication.
The existing Pages production branch is `main`. This work targets
`feature/website-mvp` and remains separate from production.

## Completed in source

| Area | Implementation |
| --- | --- |
| Website | Responsive dark blue and purple chat UI, sidebar, model selection, conversation management, Markdown and code display |
| Accounts | Firebase Google and email/password flows, profile, reset, sign-out, and per-user Firestore history |
| Attachments | Image input and local PDF text extraction with size limits |
| Voice | Browser speech recognition and playback where supported |
| Search | Optional server-side Brave search with source links |
| Gateway | Separate Cloudflare Worker source with Firebase token verification, origin checks, rate limiting, request validation, and OpenRouter model routing |
| Android | Native Kotlin app with authentication, chat, history sync, model selection, attachments, speech input and playback |
| Documentation | Local setup, API contract, security review, Android setup, and staging release checklist |

## Verification

- Website unit tests and production asset build passed.
- Desktop and mobile browser checks passed with mocked API responses.
  Mocked Firebase authentication and gateway integration checks passed.
- Gateway unit tests and Cloudflare bundle build passed. Local Cloudflare
  development runtime could not start reliably because of a WebSocket
  connection reset.
- Android debug APK assembly and local unit tests passed using local SDK
  tools. Device execution and live Google sign-in remain unverified.
- Firebase emulator checks cover email authentication and Firestore ownership.
  The assertions passed, although the Firebase CLI reported an unexpected
  error during emulator shutdown on Windows. See the release checklist.
- Website and gateway dependency audits reported no vulnerabilities after
  removing unused Firebase test SDK dependencies.

## Missing or unverified

- The new gateway and Firestore rules have not been published. Real account,
  provider, search, and cross-device sync testing require a staging environment.
- Public Firebase app settings and a secure gateway URL must be supplied for
  the clients. Android also needs its registered app ID and web OAuth client ID.
- Search requires a separately configured Brave secret. Paid models are
  disabled by default. Image generation, server speech processing, streaming,
  and OCR for scanned PDFs are unavailable.
- The existing production Worker remains unauthenticated. The new gateway
  does not secure that separate endpoint.

## Next development tasks

1. Review the security controls and establish a separate Firebase staging
   project, approved origins, rate-limit namespace, and provider spending caps.
2. Configure staging secrets through Cloudflare secret management and review
   the generated Worker configuration before any approved deployment.
3. After approval, publish staging rules and gateway. Test rejected tokens,
   quotas, free model fallback, optional search, and account isolation.
4. Run live web and Android sign-in, attachment, history sync, and voice tests
   on supported devices. Add monitoring and privacy and retention policies.
5. Coordinate migration of the legacy Worker with its owner and establish a
   rollback plan before considering production changes.
