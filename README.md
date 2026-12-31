# DARK X AI (DXR)

DARK X AI is a multi-model assistant with a responsive website, an Android
client, and an isolated Cloudflare Worker gateway. The clients use Firebase
Authentication and Firestore for account-specific conversation history.

## Project layout

| Path | Purpose |
| --- | --- |
| `index.html`, `app.js`, `styles.css` | Website interface |
| `api.js`, `models.js`, `attachments.js` | Model, chat, and attachment handling |
| `backend/` | New authenticated gateway and local tests |
| `android/` | Native Android application |
| `firestore.rules` | User-owned conversation access rules |
| `build.mjs` | Builds public website assets into `dist/` |

## Start here

1. Read [WEBSITE_SETUP.md](WEBSITE_SETUP.md) to run the website.
2. Read [API_DOCUMENTATION.md](API_DOCUMENTATION.md) for gateway contracts.
3. Read [ANDROID_SETUP.md](ANDROID_SETUP.md) for the Android project.
4. Review [SECURITY.md](SECURITY.md) before using real accounts or data.
5. Follow [DEPLOYMENT.md](DEPLOYMENT.md) for the release checklist.
6. Review [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md) for verification and
   remaining tasks.
7. Follow [STAGING_SETUP.md](STAGING_SETUP.md) for isolated staging configuration.

The existing production website and Worker are separate from the new gateway.
This branch does not deploy, change production settings, or merge into main.
The secure gateway requires configuration before authenticated features work.
