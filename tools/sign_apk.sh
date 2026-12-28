#!/usr/bin/env bash
set -euo pipefail
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
if [[ $# -ne 2 ]]; then echo "Usage: $0 INPUT.apk OUTPUT.apk" >&2; exit 2; fi
source "$ROOT_DIR/tools/java_env.sh"
source "$ROOT_DIR/tools/android_env.sh"
configure_gradle_java
configure_android_tools "$ROOT_DIR"
INPUT_APK="$1"
OUTPUT_APK="$2"
PLATFORM_KEY="${MG4_PLATFORM_KEY:-$ROOT_DIR/tools/signing/platform.pk8}"
PLATFORM_CERT="${MG4_PLATFORM_CERT:-$ROOT_DIR/tools/signing/platform.x509.pem}"
for required in "$INPUT_APK" "$PLATFORM_KEY" "$PLATFORM_CERT"; do
    if [[ ! -f "$required" ]]; then echo "Required file is missing: $required" >&2; exit 1; fi
done
python3 - "$INPUT_APK" "$OUTPUT_APK" <<'PY'
from pathlib import Path
import sys
if Path(sys.argv[1]).resolve()==Path(sys.argv[2]).resolve():
    sys.exit('Input and output APK must be different files.')
PY
mkdir -p "$(dirname "$OUTPUT_APK")"
SIGN_TMP_DIR="$(mktemp -d "$(dirname "$OUTPUT_APK")/.platform-signing.XXXXXX")"
trap 'rm -rf "$SIGN_TMP_DIR"' EXIT
"$MG4_BUILD_TOOLS_DIR/zipalign" -f -p 4 "$INPUT_APK" "$SIGN_TMP_DIR/aligned.apk"
"$MG4_BUILD_TOOLS_DIR/apksigner" sign \
    --key "$PLATFORM_KEY" --cert "$PLATFORM_CERT" \
    --v1-signing-enabled true --v2-signing-enabled true --v4-signing-enabled false \
    --out "$SIGN_TMP_DIR/signed.apk" "$SIGN_TMP_DIR/aligned.apk"
python3 "$ROOT_DIR/tools/verify_apk_signature.py" "$SIGN_TMP_DIR/signed.apk" "$PLATFORM_CERT" "$MG4_BUILD_TOOLS_DIR/apksigner"
"$MG4_BUILD_TOOLS_DIR/zipalign" -c -p 4 "$SIGN_TMP_DIR/signed.apk"
mv -f "$SIGN_TMP_DIR/signed.apk" "$OUTPUT_APK"
python3 - "$OUTPUT_APK" <<'PY'
from pathlib import Path
import hashlib,sys
p=Path(sys.argv[1])
p.with_suffix(p.suffix+'.sha256').write_text(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.name+'\n')
PY
echo "Signed APK: $OUTPUT_APK"
echo "SHA-256:    $OUTPUT_APK.sha256"
