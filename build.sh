#!/usr/bin/env bash
# Requires JDK 17, Android SDK platform 34 and build-tools 34.0.0.
set -euo pipefail
cd "$(dirname "$0")"

: "${VERSION_CODE:=100}" "${VERSION_NAME:=1.0}"
: "${KEYSTORE:?Set KEYSTORE to your local keystore path}" "${KEYSTORE_PASS:?Set KEYSTORE_PASS}"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
: "${SDK:?Set ANDROID_SDK_ROOT or ANDROID_HOME}"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"
B=build
export KEYSTORE_PASS
JAVAC_VERSION=$(javac -version 2>&1)
[[ "$JAVAC_VERSION" == "javac 17."* ]] || { echo "JDK 17 required (found $JAVAC_VERSION)" >&2; exit 1; }
test -f "$JAR" || { echo "Missing Android SDK platform 34" >&2; exit 1; }
test -x "$BT/aapt2" || { echo "Missing Android SDK build-tools 34.0.0" >&2; exit 1; }

rm -rf "$B"
mkdir -p "$B/gen" "$B/classes" "$B/dex" dist
rm -f dist/MonDrive.apk dist/MonDrive.apk.idsig dist/version.json
"$BT/aapt2" compile --dir app/res -o "$B/resources.zip"
"$BT/aapt2" link -o "$B/app.apk" -I "$JAR" --manifest app/AndroidManifest.xml \
  -A app/assets --java "$B/gen" --min-sdk-version 21 --target-sdk-version 31 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" -0 arsc \
  "$B/resources.zip"

python3 licensing/android/generate-config.py
find app/java "$B/gen" -type f -name '*.java' | LC_ALL=C sort > "$B/sources.txt"
javac -Xlint:-options -encoding UTF-8 -source 8 -target 8 -bootclasspath "$JAR" \
  -d "$B/classes" @"$B/sources.txt"
test -f "$B/classes/mn/mondrive/app/MainActivity.class"
jar cf "$B/classes.jar" -C "$B/classes" .
"$BT/d8" --release --lib "$JAR" --min-api 21 --output "$B/dex" "$B/classes.jar"
test -s "$B/dex/classes.dex"
(cd "$B/dex"; zip -q -j ../app.apk ./*.dex)
"$BT/zipalign" -f 4 "$B/app.apk" "$B/aligned.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass env:KEYSTORE_PASS --ks-key-alias mondrive \
  --v1-signing-enabled true --v2-signing-enabled true --out dist/MonDrive.apk "$B/aligned.apk"
rm -f dist/MonDrive.apk.idsig
"$BT/apksigner" verify --min-sdk-version 21 --verbose dist/MonDrive.apk
"$BT/zipalign" -c 4 dist/MonDrive.apk

python3 - "$VERSION_CODE" "$VERSION_NAME" <<'PY'
import hashlib
import json
import pathlib
import sys

out = pathlib.Path("dist")
digest = hashlib.sha256((out / "MonDrive.apk").read_bytes()).hexdigest()
meta = {"versionCode": int(sys.argv[1]), "versionName": sys.argv[2], "sha256": digest}
(out / "version.json").write_text(json.dumps(meta) + "\n", encoding="utf-8")
print(json.dumps(meta))
PY
