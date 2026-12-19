# Account settings rollout

Keep the existing production database, JWT_SECRET, frontend origin and API cookie host. Apply schema updates before routing traffic to the new build. The project currently uses Hibernate schema update. New fields include users.google_subject (unique and nullable), users.login_otp (nullable boolean) and login_sessions.push_endpoint (nullable, 2048 characters).

## Sessions and migration

- Existing signed refresh cookies with a matching active login_sessions row survive deployment. Revoked, expired and older tokens with no session record require sign-in. Never manufacture session rows from local storage.
- At sign-in or restore, the browser imports supported values from settingsCenter:<userId>. Server values win. Fields are removed locally only after a successful response. Each old browser must visit the app to migrate its own data. Local OTP, provider links, device records and history are never trusted.
- Theme, language and consent load before rendering authenticated pages. A temporary session restore failure offers Retry. Existing third-party cookie restrictions still apply when frontend and API use unrelated sites.

## Environment

Set these in the backend secret manager. Never put the private keys in React environment variables.

| Variable | Use |
| --- | --- |
| FRONTEND_ORIGIN | Exact frontend origin with scheme and port if needed, no trailing slash |
| BREVO_API_KEY, BREVO_SENDER_EMAIL | Transactional mail API key and verified sender |
| GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET | Google web OAuth client with the frontend registered as an authorized JavaScript origin. Use the same origin for popup code exchange. |
| VAPID_PUBLIC_KEY | Base64url raw uncompressed P-256 public key |
| VAPID_PRIVATE_PKCS8 | Base64 DER PKCS#8 private key for that public key |
| VAPID_CONTACT | Operator contact such as mailto:support@example.com |

Use a stable VAPID key pair. If no pair exists, run the following once in a private Node terminal and store the output directly in your secret manager. Do not commit the output.

```js
const { generateKeyPairSync } = require("node:crypto");
const { publicKey, privateKey } = generateKeyPairSync("ec", { namedCurve: "prime256v1" });
const { x, y } = publicKey.export({ format: "jwk" });
console.log("VAPID_PUBLIC_KEY", Buffer.concat([Buffer.from([4]), Buffer.from(x, "base64url"), Buffer.from(y, "base64url")]).toString("base64url"));
console.log("VAPID_PRIVATE_PKCS8", privateKey.export({ type: "pkcs8", format: "der" }).toString("base64"));
```

## Acceptance checks

1. Enable email OTP using a test mailbox. Sign in from another browser. Confirm the password alone issues no cookie. Codes expire after five minutes with five attempts. Challenges are in process memory, so use one backend instance or sticky routing during verification. A restart requires a fresh code.
2. Link a Google account with a verified matching email, reload Settings and unlink it. Linking does not enable passwordless sign-in.
3. Serve the production frontend over HTTPS. Allow notifications in Settings on a supported browser. Trigger an order status change in staging. Check that the generic push opens /orders. The supported push service hosts are fcm.googleapis.com, updates.push.services.mozilla.com and web.push.apple.com. Sign out to revoke the session. Re-enable push on a new session.
4. Change language and privacy preferences. Verify another browser after reload. Customer-facing labels use English, Hindi and Gujarati. Untranslated strings and user-generated content retain their original text. Active orders and operational records remain available for fulfilment.
