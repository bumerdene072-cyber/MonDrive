# Cloudflare deployment prerequisites

Production deployment has not been authorized or performed. The owner must first confirm the intended Cloudflare account and provide access through an approved secure setup. Create a persistent D1 database named `mondrive-license` once, and configure the Worker with the D1 ID as described in `licensing/README.md`.

The checked-in `deploy.sh` is a preparation script, not an active automatic deployment. No Cloudflare deploy workflow is enabled. Once account authorization and secure configuration are complete, deploy and test against QPay sandbox credentials and a separate test D1 database before enabling live payments. Never put API tokens, payment secrets, or private signing keys into Git.
