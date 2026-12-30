# Security review

## Findings

- The deployed legacy Worker accepted a chat request without a Firebase token.
  Its source has wildcard CORS and no visible per-user rate limiter. Its
  OpenRouter key is a Cloudflare secret binding. No production changes were made.
- The production website contains public Firebase web configuration. Firebase
  client configuration is public by design. Restrict API keys and authorized
  domains and review Firebase rules.
- No private provider keys or service-account credentials belong in this
  repository.

## Controls in the new gateway

- Firebase ID tokens are verified with Google signing keys, including
  signature, issuer, audience, expiry, and subject checks.
- Protected routes fail closed without a rate-limit binding. Cloudflare rate
  limits are approximate and location-dependent. Use a strict global quota
  service or provider spending caps for hard cost ceilings.
- Origins are allowlisted for browsers. Native clients still require valid
  tokens. CORS is not an authentication mechanism.
- Request size, message count, roles, image data URLs, and model capabilities
  are validated. Paid use requires server permission and explicit confirmation.
- The web UI sanitizes Markdown and disables raw image HTML. Search links are
  restricted to HTTP and HTTPS. Retrieved text and PDFs remain untrusted.
- Firestore rules restrict chat access to the authenticated owner. Review and
  test rules before publishing them.

## Remaining risks

The new gateway and rules have not been deployed or verified against a live
Firebase project. The legacy Worker remains public until its owner approves
a migration. Firebase ID token revocation is not checked by the gateway.
Client-side history caches are accessible to anyone with the browser profile.
Review retention, privacy notices, provider terms, abuse monitoring, quota
limits, and incident response before public release.

Never commit `.env`, service-account JSON, keystores, provider keys, or
Cloudflare API tokens. Rotate any exposed secret and remove it from history
using an approved incident procedure.
