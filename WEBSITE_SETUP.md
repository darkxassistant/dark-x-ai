# DARK X AI website

A responsive, static website for the existing DXR Worker. No build step or
provider key is required for the browser client.

## Run locally

1. Install Node.js 20 or newer.
2. From the repository root, run `npm start`.
3. Open `http://127.0.0.1:8080`.
4. Run `npm test` to check the API adapter using simulated responses.

The local server listens on the loopback interface only. The browser connects
directly to the existing Worker for models and chat. Sending a message makes a
real API request and may consume provider quota or incur charges for paid
models. Auto uses the observed `openrouter/free` router. Paid or unknown-price
models require confirmation in the interface.

## Enable Firebase sign-in

1. Create or select a Firebase project and register a web app.
2. Enable Google and Email/Password in Firebase Authentication.
3. Add the local or intended website domain to Firebase Authentication's
   authorized domains. Use a development project while testing.
4. Copy the public web app values into `config.js` (`apiKey`, `authDomain`,
   `projectId`, and `appId`). Restart or refresh the website.

The Firebase SDK is loaded from Google's CDN when configuration is present.
The included empty values leave account sign-in disabled until configured.
Firebase web configuration identifies the project and is intended for client
use. Never put service-account credentials, OpenRouter keys, or other server
secrets in these files.

## API integration and limits

- `GET /api/models` returned an OpenRouter-style `data` array. The selector
  includes text chat models and groups models with zero prompt and completion
  prices as free. Actual availability and other charges may vary.
- `POST /api/chat` was verified with `{ model, messages }` containing text
  messages. The client reads `choices[0].message.content`. The Auto model
  was tested using `openrouter/free`.
- Image selection provides a local preview only. The verified contract covers
  text, so the website blocks sending while an image is attached.
- PDF, voice, web search, streaming responses, and server-side chat history
  are not integrated.
- History is stored in browser localStorage, separately for each Firebase UID
  and the guest workspace. It does not sync across devices. Anyone with access
  to the browser profile can access this local data. Use the sidebar controls
  to delete individual chats or clear the current workspace.

## Security boundary

Firebase sign-in currently controls the local account experience only. The
observed chat request succeeded without a Firebase token, and the website does
not claim that the Worker enforces authentication. Before public use, review
the Worker separately for verified Firebase ID tokens, authorization, rate
limits, request limits, and cost controls. Coordinate any backend change with
the production owner. This website does not change or deploy the Worker.

## File guide

- `index.html` contains the interface and accessible controls.
- `styles.css` contains the responsive theme and layout.
- `app.js` handles interactions, local history, and safe text rendering.
- `api.js` contains the Worker request and response adapter.
- `firebase-auth.js` contains Firebase authentication integration.
- `config.js` holds public configuration and the API address.
- `dev-server.mjs` serves the files locally. `tests/api.test.js` tests the
  adapter without contacting production.
