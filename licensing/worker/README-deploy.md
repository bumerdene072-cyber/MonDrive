# Deploy via GitHub Actions

For a CLI-free deploy, create a Cloudflare D1 database named mondrive-license (do not delete it on later deployment). In GitHub repository Actions secrets add:
- CLOUDFLARE_API_TOKEN (restricted to the chosen account, Workers Scripts edit, D1 edit, and the minimum required Workers permissions)
- CLOUDFLARE_ACCOUNT_ID
- D1_DATABASE_ID

After securely configuring these, set repository variable DEPLOY_MONDRIVE_LICENSE=true only when ready to deploy. The **Deploy MonDrive licensing Worker** workflow will run on a push to the licensing branch, initialize schema idempotently and deploy the Worker. Runtime QPay and signing secrets are added in Cloudflare, not committed. Set DEPLOY_MONDRIVE_LICENSE=false whenever you want to pause deployments. The app's production APK additionally requires the Worker URL, public receipt verification key, and stable Android signing key.
