#!/usr/bin/env bash

configure_android_tools() {
    local project_dir="$1" sdk_dir
    sdk_dir="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
    if [[ -z "$sdk_dir" && -f "$project_dir/local.properties" ]]; then
        sdk_dir="$(python3 - "$project_dir/local.properties" <<'PY'
import sys
from pathlib import Path
for line in Path(sys.argv[1]).read_text().splitlines():
    if line.startswith('sdk.dir='):
        print(line.split('=', 1)[1].replace('\\:', ':').replace('\\\\', '\\'))
        break
PY
)"
    fi
    if [[ -z "$sdk_dir" ]]; then
        if [[ -d "$HOME/Library/Android/sdk" ]]; then sdk_dir="$HOME/Library/Android/sdk"
        else sdk_dir="$HOME/Android/Sdk"; fi
    fi
    if [[ ! -d "$sdk_dir/build-tools" ]]; then
        echo 'Android SDK not found. Set ANDROID_SDK_ROOT or sdk.dir in local.properties.' >&2
        return 1
    fi
    MG4_BUILD_TOOLS_DIR="$(python3 - "$sdk_dir/build-tools" <<'PY'
import re,sys
from pathlib import Path
dirs=[p for p in Path(sys.argv[1]).iterdir() if re.fullmatch(r'\d+(\.\d+)+',p.name)
      and all((p/n).is_file() for n in ['apksigner','zipalign','aapt'])]
if not dirs: sys.exit('Install Android SDK Build Tools (apksigner, zipalign, aapt).')
print(max(dirs,key=lambda p:tuple(map(int,p.name.split('.')))))
PY
)" || return 1
    MG4_ADB="$sdk_dir/platform-tools/adb"
    export MG4_BUILD_TOOLS_DIR MG4_ADB
}
