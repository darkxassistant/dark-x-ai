// Firebase ID tokens are signed by Google's securetoken service.
const keysUrl = "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
let cachedKeys;
let expiresAt = 0;
let lastRefresh = 0;

function decodePart(part) {
  if (!/^[A-Za-z0-9_-]+$/.test(part)) throw new Error("Invalid token");
  const raw = atob(part.replace(/-/g, "+").replace(/_/g, "/"));
  return Uint8Array.from(raw, char => char.charCodeAt(0));
}

async function getKeys(fetcher, now) {
  if (cachedKeys && now < expiresAt) return cachedKeys;
  const response = await fetcher(keysUrl, { signal: AbortSignal.timeout(10000) });
  if (!response.ok) throw new Error("Key service unavailable");
  const body = await response.json();
  if (!Array.isArray(body.keys)) throw new Error("Invalid key set");
  const maxAge = Number(response.headers.get("cache-control")?.match(/max-age=(\d+)/)?.[1] || 300);
  cachedKeys = body.keys;
  lastRefresh = now;
  expiresAt = now + Math.min(maxAge, 3600) * 1000;
  return cachedKeys;
}

export async function verifyIdToken(token, projectId, options = {}) {
  const now = options.now ?? Date.now();
  const fetcher = options.fetcher ?? fetch;
  if (!projectId || typeof token !== "string" || token.length > 16000) throw new Error("Invalid token");
  const parts = token.split(".");
  if (parts.length !== 3) throw new Error("Invalid token");
  const decoder = new TextDecoder();
  const header = JSON.parse(decoder.decode(decodePart(parts[0])));
  const claims = JSON.parse(decoder.decode(decodePart(parts[1])));
  if (header.alg !== "RS256" || typeof header.kid !== "string" ||
      claims.aud !== projectId || claims.iss !== "https://securetoken.google.com/" + projectId ||
      typeof claims.sub !== "string" || !claims.sub.length || claims.sub.length > 128 ||
      !Number.isFinite(claims.exp) || claims.exp <= now / 1000 ||
      !Number.isFinite(claims.iat) || claims.iat > now / 1000 + 30 ||
      !Number.isFinite(claims.auth_time) || claims.auth_time > now / 1000 + 30) {
    throw new Error("Invalid token claims");
  }
  let keys = await getKeys(fetcher, now);
  let jwk = keys.find(key => key.kid === header.kid && key.kty === "RSA");
  // Allow key rotation without permitting arbitrary kids to trigger every fetch.
  if (!jwk && now - lastRefresh > 60000) {
    expiresAt = 0;
    keys = await getKeys(fetcher, now);
    jwk = keys.find(key => key.kid === header.kid && key.kty === "RSA");
  }
  if (!jwk) throw new Error("Unknown signing key");
  const key = await crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
  const valid = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key,
    decodePart(parts[2]), new TextEncoder().encode(parts[0] + "." + parts[1]));
  if (!valid) throw new Error("Invalid signature");
  return { uid: claims.sub };
}
