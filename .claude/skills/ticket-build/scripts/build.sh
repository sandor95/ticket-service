#!/usr/bin/env bash
# ticket-service build. Usage: build.sh [--online] [--java-home DIR] [--maven-repo DIR] <step>... [-- <extra Maven args>]
#
# Steps: check, compile, unit, it, docs, release, all. Every step is one 'mvn clean ...' run, offline
# unless --online is given. MAVEN_ARGS and MAVEN_OPTS of the caller are removed, so no machine
# setting (for example a TLS trust store) reaches the build; .mvn/maven.config still applies.
# With --online on Windows, MAVEN_OPTS is set for this run only to the Windows certificate store.
# --maven-repo (default: TS_MAVEN_REPO, then the Maven default) selects the local repository.

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
LOG_DIR="$ROOT/.build-logs"
OFFLINE=(-o)
STEPS=()
EXTRA=()
REPO=()
[[ -n "${TS_MAVEN_REPO:-}" ]] && REPO=("-Dmaven.repo.local=$TS_MAVEN_REPO")

while (($# > 0)); do
    case "$1" in
        --online) OFFLINE=() ;;
        --java-home) export JAVA_HOME="$2"; export PATH="$2/bin:$PATH"; shift ;;
        --maven-repo) REPO=("-Dmaven.repo.local=$2"); shift ;;
        --) shift; EXTRA=("$@"); break ;;
        check | compile | unit | it | docs | release | all) STEPS+=("$1") ;;
        *) echo "usage: build.sh [--online] [--java-home DIR] [--maven-repo DIR] check|compile|unit|it|docs|release|all... [-- args]" >&2; exit 2 ;;
    esac
    shift
done
((${#STEPS[@]} > 0)) || { echo "build.sh: no step given" >&2; exit 2; }
if [[ "${EXTRA[*]-}" == *javax.net.ssl.* ]]; then
    echo "build.sh: javax.net.ssl.* settings are not allowed" >&2; exit 2
fi

unset MAVEN_ARGS MAVEN_OPTS
export MAVEN_SKIP_RC=true
# Online on Windows: trust the operating system's certificate store (no trust-store file, no
# password), so downloads work without the machine's MAVEN_ARGS / MAVEN_OPTS. Only this process
# and its children see the value; the user's environment is unchanged.
if ((${#OFFLINE[@]} == 0)); then
    case "${OSTYPE:-}" in
        msys* | cygwin* | win32*) export MAVEN_OPTS="-Djavax.net.ssl.trustStoreType=Windows-ROOT" ;;
    esac
fi
# Windows with a non-ASCII user home: the JDK creates unix-domain sockets (Selector wakeup) in the
# temp directory and fails there ("Unable to establish loopback connection"), which breaks every
# test that opens a server socket. JAVA_TOOL_OPTIONS also reaches the forked test JVMs.
case "${OSTYPE:-}" in
    msys* | cygwin* | win32*)
        if printf '%s' "${TEMP:-}${TMP:-}${HOME:-}" | LC_ALL=C grep -q '[^ -~]'; then
            UDS_DIR="${TS_UDS_TMPDIR:-C:/temp/jdk-uds}"
            mkdir -p "$UDS_DIR"
            export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-Djdk.net.unixdomain.tmpdir=$UDS_DIR"
        fi
        ;;
esac

MVN=mvn
[[ -f "$ROOT/mvnw" ]] && MVN=./mvnw

goals_of() {
    case "$1" in
        check) echo "validate" ;;
        compile) echo "test-compile" ;;
        unit) echo "test" ;;
        it) echo "verify -Dskip.unit.test=true" ;;
        docs) echo "-pl docs generate-resources" ;;
        release) echo "release:prepare release:perform -DpushChanges=false -DlocalCheckout=true -Dgoals=install" ;;
        all) echo "verify" ;;
    esac
}

summarize() {
    grep -E '^\[[A-Z]+\] .* (SUCCESS|FAILURE|SKIPPED) \[' "$1"
    grep -E '^\[[A-Z]+\] (Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD |Rule violated)' "$1"
    grep -E '^\[ERROR\] ' "$1" | grep -v -E 'Help|Re-run|full stack|more information|refer to|After correcting|-rf :' | head -15
    echo "log: $1"
}

mkdir -p "$LOG_DIR"
cd "$ROOT" || exit 2
for step in "${STEPS[@]}"; do
    # shellcheck disable=SC2046 # goals_of returns several words on purpose
    cmd=("$MVN" -B -ntp "${OFFLINE[@]}" "${REPO[@]}" clean $(goals_of "$step") "${EXTRA[@]}")
    log="$LOG_DIR/$(date +%Y%m%d-%H%M%S)-$step.log"
    echo "== $step: ${cmd[*]}"
    "${cmd[@]}" >"$log" 2>&1
    status=$?
    summarize "$log"
    if ((status != 0)); then
        echo "== $step: FAILED"
        exit 1
    fi
    echo "== $step: OK"
done
