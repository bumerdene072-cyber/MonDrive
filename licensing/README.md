# MonDrive — device licensing (feature branch)

This branch is isolated from the current public APK until the real Cloudflare Worker, QPay, and stable Android release keystore have been configured and tested.

## License rules
- First successful online registration starts 48 hours, measured by the server. D1 retains first_seen/trial_until across app deletion. No first-launch offline trial.
- One-time MNT 88,000 per device. QPay Merchant V2 invoice; callback verifies the provider payment by invoice ID, exact amount/currency/status. The app polls **our** status only, not QPay; “Төлбөр шалгах” is an explicit fallback check.
- Admin generates a device-bound single-use serial (30 days to redeem); signed paid receipt remains valid offline without expiry. No constant/shared unlock code.
- On Android 8+, Android ID is scoped by app signing key, device and Android user. Reinstall with same signing key restores server history. Factory reset, user/profile change, changed signing certificate, cloned/rooted devices can change or spoof the identifier. Do not promise tamper-proof DRM. The receipt is pseudonymous, no IMEI/VIN/GPS or bank credentials are uploaded by licensing.
- A trial is usable offline in the same boot with a signed receipt and monotonic clock. A restart may require connectivity to validate trial expiry; paid receipts are verified locally. Do not interrupt an already-open map if a trial expires mid-trip; lock on return home. Payment controls are hidden when device motion is detected.

## Cloudflare
1. Create D1 database named `mondrive-license` (separate database for sandbox and production), and copy database ID. Run schema.sql once (idempotent).
2. Deploy `licensing/worker/index.mjs` as Worker `mondrive-license`, binding D1 as `DB`. use wrangler.toml with the actual database ID. A deploy script is included; set CLOUDFLARE_API_TOKEN, CLOUDFLARE_ACCOUNT_ID and D1_DATABASE_ID securely (no values in repo).
3. Set runtime secrets in **Workers → Worker → Settings → Variables and Secrets**:
   - QPAY_CLIENT_ID, QPAY_CLIENT_SECRET, QPAY_INVOICE_CODE
   - QPAY_MODE = sandbox or production (do not use production D1 for sandbox)
   - PUBLIC_BASE_URL = the exact Worker HTTPS origin, no trailing slash
   - LICENSE_PRIVATE_KEY = Base64 PKCS#8 DER RSA key (generate independently from Android signing key)
   - ADMIN_TOKEN and RATE_SECRET: distinct cryptographically random strings, >=32 chars.
4. Use `/admin` to sign in with ADMIN_TOKEN. Never give the admin key to customers. D1 tables retain devices, invoices, payments and redeemed serials. Configure Cloudflare WAF/rate limiting and backups before public rollout. Admin currently displays latest 500 devices and aggregate counters; no payment refund/revocation automation. Review ambiguous upstream invoice creations in QPay before any manual recovery; do not create duplicates.
5. Use public key matching LICENSE_PRIVATE_KEY (Base64 X.509/SPKI DER), never the private key, in GitHub repository variable LICENSE_PUBLIC_KEY. Set LICENSE_API_URL to Worker HTTPS origin. Keep KEYSTORE_B64 and KEYSTORE_PASS from the stable Android release key in GitHub Actions secrets. Do not publish an APK signed with ephemeral test keys; Android ID would change.
6. Generate independent RSA license key locally (OpenSSL, keep private key offline): `openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out license-private.pem`; `openssl pkcs8 -topk8 -nocrypt -in license-private.pem -outform DER | openssl base64 -A` is private Worker secret; `openssl pkey -in license-private.pem -pubout -outform DER | openssl base64 -A` is public APK value. Never paste either private key/password or QPay credentials into chat or Git history.

## Tests
Node 22+ (node:sqlite): `node --test licensing/tests/worker.test.mjs`.
Mock QPay tests cover device enrollment, 48-hour persistence, serial authorization, amount/currency/status, and idempotent callbacks. They are not real QPay payments. Verify actual sandbox callback and provider response schema, expiry/reinstall, paid restore, and physical Android 9 before publishing. Then use production credentials and a new production DB; no real charge until merchant owner approves final test.
