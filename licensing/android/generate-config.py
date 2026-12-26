import base64, os, pathlib, re
from urllib.parse import urlsplit
base = os.environ.get("LICENSE_API_URL", "")
key = os.environ.get("LICENSE_PUBLIC_KEY", "")
u = urlsplit(base)
if u.scheme != "https" or not u.hostname or u.username or u.password or u.path or u.query or u.fragment or not re.fullmatch(r"https://[A-Za-z0-9.-]+(?::443)?",base):
    raise SystemExit("Set LICENSE_API_URL to the HTTPS Worker origin (no trailing slash)")
try:
    decoded=base64.b64decode(key,validate=True)
    assert len(decoded)>200 and len(decoded)<1024
except Exception:
    raise SystemExit("Set LICENSE_PUBLIC_KEY to a base64 DER RSA public key")
path=pathlib.Path("build/gen/mn/mondrive/app/LicenseConfig.java")
path.parent.mkdir(parents=True, exist_ok=True)
path.write_text('package mn.mondrive.app;\nfinal class LicenseConfig {\n static final String API_URL = "'+base+'";\n static final String PUBLIC_KEY = "'+key+'";\n}\n',encoding="utf-8")
