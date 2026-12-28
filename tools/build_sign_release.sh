#!/usr/bin/env bash
# Build and sign the navigation app in one step, same workflow as MG4-ABttrLnchr.
#   ./tools/build_sign_release.sh                         reskin
#   ./tools/build_sign_release.sh --rollback              rollback APK
#   ./tools/build_sign_release.sh --version-code 610600510
set -euo pipefail
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT_DIR"
source "$ROOT_DIR/tools/java_env.sh"
source "$ROOT_DIR/tools/android_env.sh"
configure_gradle_java
configure_android_tools "$ROOT_DIR"
for required in "${MG4_PLATFORM_KEY:-$ROOT_DIR/tools/signing/platform.pk8}" "${MG4_PLATFORM_CERT:-$ROOT_DIR/tools/signing/platform.x509.pem}"; do
    if [[ ! -f "$required" ]]; then echo "Required file is missing: $required" >&2; exit 1; fi
done
NAME=MG4-ABttrNav
for arg in "$@"; do
    if [[ "$arg" == --rollback ]]; then NAME=MG4-ABttrNav-rollback; fi
done
UNSIGNED_APK="$ROOT_DIR/build/$NAME-unsigned.apk"
python3 "$ROOT_DIR/tools/build.py" "$@" --out "$UNSIGNED_APK"
VERSION_CODE="$("$MG4_BUILD_TOOLS_DIR/aapt" dump badging "$UNSIGNED_APK" | python3 -c \
    'import re,sys; m=re.search(r"versionCode=\x27(\d+)\x27",sys.stdin.read()); print(m.group(1) if m else "")')"
if [[ ! "$VERSION_CODE" =~ ^[0-9]+$ ]]; then echo 'Could not read versionCode from the built APK.' >&2; exit 1; fi
"$ROOT_DIR/tools/sign_apk.sh" "$UNSIGNED_APK" "$ROOT_DIR/dist/$NAME-v${VERSION_CODE}-platform.apk"
