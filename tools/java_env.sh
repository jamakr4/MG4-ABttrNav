#!/usr/bin/env bash
# Adapted from Jan's MG4-360-Camera-App/tools/java_env.sh.

usable_gradle_jdk() {
    [[ -x "$1/bin/java" && -x "$1/bin/jlink" ]] || return 1
    local spec
    spec="$("$1/bin/java" -XshowSettings:properties -version 2>&1 | sed -n 's/^[[:space:]]*java.specification.version = //p')"
    [[ "$spec" == 17 || "$spec" == 21 ]]
}

resolve_gradle_java_home() {
    if [[ -n "${JAVA_HOME:-}" ]] && usable_gradle_jdk "$JAVA_HOME"; then
        printf '%s\n' "$JAVA_HOME"
        return 0
    fi
    local candidate version
    candidate='/Applications/Android Studio.app/Contents/jbr/Contents/Home'
    if usable_gradle_jdk "$candidate"; then
        printf '%s\n' "$candidate"
        return 0
    fi
    if [[ -x /usr/libexec/java_home ]]; then
        for version in 21 17; do
            candidate="$(/usr/libexec/java_home -v "$version" 2>/dev/null || true)"
            if usable_gradle_jdk "$candidate"; then
                printf '%s\n' "$candidate"
                return 0
            fi
        done
    fi
    if command -v java >/dev/null 2>&1; then
        candidate="$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^[[:space:]]*java.home = //p')"
        if usable_gradle_jdk "$candidate"; then
            printf '%s\n' "$candidate"
            return 0
        fi
    fi
    return 1
}

configure_gradle_java() {
    local resolved_java_home
    resolved_java_home="$(resolve_gradle_java_home)" || {
        echo 'JDK 17 or 21 with jlink is required (Android Studio JBR also works).' >&2
        return 1
    }
    export JAVA_HOME="$resolved_java_home"
    export PATH="$JAVA_HOME/bin:$PATH"
}
