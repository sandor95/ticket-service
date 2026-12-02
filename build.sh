#!/usr/bin/env bash
# Local build of ticket-service with the Maven Wrapper (./mvnw) and the project's own Maven settings.

set -euo pipefail

usage() {
    cat <<'EOF'
Usage: ./build.sh [--online] [--java-home DIR] [--maven-repo DIR] [Maven goals and options]

Without goals the build runs "clean verify": compile, Checkstyle, unit tests with JaCoCo,
integration tests (Testcontainers, needs Docker) and the documentation.

Options:
  --online          allow downloads (default: offline, -o)
  --java-home DIR   JDK to build with (default: $TS_JAVA_HOME, then $JAVA_HOME); its major
                    version must equal <repo.java.version> of pom.xml
  --maven-repo DIR  local Maven repository (default: $TS_MAVEN_REPO, then the Maven default
                    ~/.m2/repository)
  -h, --help        show this help

Examples:
  ./build.sh                                   full build
  ./build.sh --online                          full build, downloads allowed
  ./build.sh clean verify -Pno-docker          without Docker (skips the Testcontainers ITs)
  ./build.sh clean install -DskipTests         jars only
  ./build.sh clean test -pl app/core-api -am   unit tests of one module

The machine's MAVEN_ARGS, MAVEN_OPTS and ~/.mavenrc never reach the build.
EOF
}

cd "$(dirname "${BASH_SOURCE[0]}")"

offline=(-o)
java_home="${TS_JAVA_HOME:-${JAVA_HOME:-}}"
maven_repo="${TS_MAVEN_REPO:-}"
while (($# > 0)); do
    case "$1" in
        --online) offline=(); shift ;;
        --java-home) [[ $# -ge 2 ]] || { echo "build.sh: --java-home needs a directory" >&2; exit 2; }
                     java_home="$2"; shift 2 ;;
        --maven-repo) [[ $# -ge 2 ]] || { echo "build.sh: --maven-repo needs a directory" >&2; exit 2; }
                      maven_repo="$2"; shift 2 ;;
        -h | --help) usage; exit 0 ;;
        *) break ;;
    esac
done
(($# > 0)) || set -- clean verify

if [[ "$*" == *javax.net.ssl.* ]]; then
    echo "build.sh: javax.net.ssl.* settings are not allowed" >&2
    exit 2
fi

[[ -n "$java_home" && -x "$java_home/bin/java" || -x "$java_home/bin/java.exe" ]] \
    || { echo "build.sh: no JDK found; pass --java-home or set TS_JAVA_HOME" >&2; exit 2; }
required="$(sed -n 's:.*<repo\.java\.version>\([0-9]*\)</repo\.java\.version>.*:\1:p' pom.xml | head -1)"
version="$("$java_home/bin/java" -version 2>&1 | sed -n 's/.*version "\([^"]*\)".*/\1/p' | head -1)"
if [[ "${version%%[.+-]*}" != "$required" ]]; then
    echo "build.sh: $java_home is Java $version, the project needs Java $required (pass --java-home or set TS_JAVA_HOME)" >&2
    exit 2
fi

unset MAVEN_ARGS MAVEN_OPTS
export MAVEN_SKIP_RC=true
export JAVA_HOME="$java_home"
export PATH="$JAVA_HOME/bin:$PATH"

case "${OSTYPE:-}" in
    msys* | cygwin* | win32*)
        # Downloads trust the Windows certificate store, for this run only.
        if ((${#offline[@]} == 0)); then
            export MAVEN_OPTS="-Djavax.net.ssl.trustStoreType=Windows-ROOT"
        fi
        # With a non-ASCII user home the JDK's unix-domain sockets need an ASCII temp directory.
        if printf '%s' "${TEMP:-}${TMP:-}${HOME:-}" | LC_ALL=C grep -q '[^ -~]'; then
            uds_dir="${TS_UDS_TMPDIR:-C:/temp/jdk-uds}"
            mkdir -p "$uds_dir"
            export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-Djdk.net.unixdomain.tmpdir=$uds_dir"
        fi
        ;;
esac

# Batch mode (-B) turns colors off, and Git Bash (mintty) is no console for the JDK: color only on a terminal,
# so that a redirected log stays free of escape codes.
color=()
if [[ -t 1 ]]; then
    color=(-Dstyle.color=always)
fi

repo=()
if [[ -n "$maven_repo" ]]; then
    repo=("-Dmaven.repo.local=$maven_repo")
fi

echo "build.sh: Java $version at $JAVA_HOME: ./mvnw -B ${color[*]} ${offline[*]} ${repo[*]} $*"
exec ./mvnw -B "${color[@]}" "${offline[@]}" "${repo[@]}" "$@"
