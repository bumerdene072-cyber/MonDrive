#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${CLOUDFLARE_API_TOKEN:?Set Cloudflare API token in a secure environment}"
: "${CLOUDFLARE_ACCOUNT_ID:?Set Cloudflare account ID}"
: "${D1_DATABASE_ID:?Create the permanent D1 database first}"
umask 077
cfg=$(mktemp -p . wrangler.deploy.XXXXXX.toml)
trap 'rm -f "$cfg"' EXIT
python3 - "$cfg" <<'PY'
import os,re,sys
from pathlib import Path
v=os.environ["D1_DATABASE_ID"]
if not re.fullmatch(r"[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}",v) or v=="00000000-0000-0000-0000-000000000000": raise SystemExit("Invalid D1_DATABASE_ID")
Path(sys.argv[1]).write_text(Path("wrangler.toml").read_text().replace("00000000-0000-0000-0000-000000000000",v))
PY
npx --yes wrangler@4.36.0 d1 execute mondrive-license --remote --file=schema.sql --config "$cfg"
npx --yes wrangler@4.36.0 deploy --config "$cfg" --keep-vars
