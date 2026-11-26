#!/usr/bin/env bash
# ticket-service build. Usage: build.sh [--online] [--java-home DIR] <step>... [-- <extra Maven args>]
#
# Steps: check, compile, unit, it, docs, release, all. Every step is one 'mvn clean ...' run, offline
# unless --online is given. MAVEN_ARGS and MAVEN_OPTS of the caller are removed, so no machine
# setting (for example a TLS trust store) reaches the build; .mvn/maven.config still applies.

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
LOG_DIR="$ROOT/.build-logs"
OFFLINE=(-o)
STEPS=()
EXTRA=()

while (($# > 0)); do
    case "$1" in
        --online) OFFLINE=() ;;
        --java-home) export JAVA_HOME="$2"; export PATH="$2/bin:$PATH"; shift ;;
        --) shift; EXTRA=("$@"); break ;;
        check | compile | unit | it | docs | release | all) STEPS+=("$1") ;;
        *) echo "usage: build.sh [--online] [--java-home DIR] check|compile|unit|it|docs|release|all... [-- args]" >&2; exit 2 ;;
    esac
    shift
done
((${#STEPS[@]} > 0)) || { echo "build.sh: no step given" >&2; exit 2; }
if [[ "${EXTRA[*]-}" == *javax.net.ssl.* ]]; then
    echo "build.sh: javax.net.ssl.* settings are not allowed" >&2; exit 2
fi

unset MAVEN_ARGS MAVEN_OPTS
export MAVEN_SKIP_RC=true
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
    cmd=("$MVN" -B -ntp "${OFFLINE[@]}" clean $(goals_of "$step") "${EXTRA[@]}")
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
