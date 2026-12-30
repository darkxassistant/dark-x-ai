# API documentation

## Existing Worker

The existing `https://dxr-api.darkxassistant.workers.dev` exposes
`GET /api/models` and `POST /api/chat`. Read-only inspection of its deployed
source confirmed text and base64 image message validation. Its chat endpoint
does not verify Firebase ID tokens. It remains unchanged.

## New gateway

The source in `backend/src/` is intended for a separately named Worker.
Configure `FIREBASE_PROJECT_ID`, `ALLOWED_ORIGINS`, `ALLOW_PAID`,
`OPENROUTER_API_KEY`, and the `USER_RATE_LIMIT` binding. The supplied
configuration targets `dxr-gateway-staging`. Review all values before release.

| Method and path | Access | Response |
| --- | --- | --- |
| `GET /health` | Public | Service status |
| `GET /api/models` | Public | `{ data: [...] }` normalized catalog |
| `POST /api/chat` | Firebase ID token | `{ choices, model, fallback }` |
| `POST /api/search` | Firebase ID token | `{ data: [{ title, url, description }] }` |

Send `Authorization: Bearer <Firebase ID token>` and JSON content type for
protected requests. A chat body contains `model`, `messages`, and
`paidConfirmed`. Message roles are `user` and `assistant`. Content is a string
or a user array containing text and a base64 data URL image. The gateway limits
request bodies to 8 MB and accepts up to 40 messages and three images.

Paid requests require both `ALLOW_PAID=true` and `paidConfirmed=true`.
The default is false. A failed free model may fall back to
`openrouter/free` for selected transient statuses. Paid models never fall back
automatically. The gateway limits output to 2,048 tokens.

Search requires a `BRAVE_SEARCH_API_KEY` secret binding. Send
`{ "query": "..." }` with up to 300 characters. Search results are treated as
untrusted reference material. A missing key returns HTTP 503.

An optional OpenAI-compatible provider can be configured with
`CUSTOM_PROVIDER_BASE_URL` (HTTPS, ending at the API version path),
`CUSTOM_PROVIDER_NAME`, `CUSTOM_PROVIDER_API_KEY` (secret), and
`CUSTOM_MODEL_CATALOG` (JSON). Each catalog entry needs `id`, `name`,
`promptPrice`, `completionPrice`, and optionally `image`. Set prices to numeric
zero only when the provider confirms the model is free. Custom model IDs are
prefixed with `custom:` in the client.

PDF text is extracted locally and included as text. Image generation, server
speech processing, and streaming are currently unavailable.

## Errors

The gateway returns JSON with an `error` string. Common statuses include 400
for invalid input, 401 for invalid authentication, 403 for denied origins or
paid requests, 413 for oversized bodies, 429 for rate limits, and 502 or 503
for upstream or configuration failures.
