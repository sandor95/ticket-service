#!/usr/bin/env bash
# ticket-service build entry point. Usage: build.sh --help
#
# Every Maven call runs with the project's own Maven configuration (.mvn/maven.config ->
# .mvn/settings.xml). MAVEN_ARGS and MAVEN_OPTS of the calling environment are removed and
# ~/.mavenrc is skipped, so no machine-specific JVM or Maven option (for example a TLS trust
# store) reaches the build.

set -Eeuo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
readonly ROOT
readonly LOG_DIR="$ROOT/target/build-logs"
readonly ALL_STEPS="check compile unit it docs release all"

STEPS=()
EXTRA_ARGS=()
OFFLINE_ARGS=()
CLEAN_PENDING=false
DRY_RUN=false
VERBOSE=false
RELEASE_DRY_RUN=false
JAVA_HOME_ARG=""
RELEASE_VERSION=""
DEV_VERSION=""
MVN=""

usage() {
    cat <<'EOF'
Usage: build.sh [options] <step> [<step>...] [-- <extra Maven args>]

Steps (run in the order given):
  check     Maven module consistency (every pom.xml is in the reactor) + mvn validate
            (Enforcer dependency convergence, Checkstyle)
  compile   generate sources (OpenAPI clients) and compile main and test code
  unit      unit tests (surefire, *Test) with the JaCoCo report and coverage check
  it        integration tests only (failsafe, *IT)
  docs      AsciiDoc documentation of the docs module
  release   maven-release-plugin prepare + perform, local only: no push, no deploy
  all       clean, check, compile, unit tests, integration tests and docs in one Maven run;
            never releases

Options:
  --clean                run 'clean' before the first Maven step
  --offline              Maven offline mode (-o)
  --java-home DIR        JDK to build with (default: $TS_JAVA_HOME, then $JAVA_HOME); its major
                         version must equal <repo.java.version> of the root pom.xml
  --release-version V    release version (default: the current version without -SNAPSHOT)
  --dev-version V        next development version (default: chosen by maven-release-plugin)
  --release-dry-run      'release' runs only release:prepare -DdryRun=true (no commit, no tag)
  --dry-run              print the Maven commands without running them
  --verbose              stream the full Maven output instead of a summary
  -h, --help             show this help

Extra Maven arguments after '--' go to every Maven call. Settings overrides (-s, -gs) and
javax.net.ssl.* properties are rejected.

Environment:
  TS_JAVA_HOME           JDK used when --java-home is not given
  TS_UDS_TMPDIR          Windows only: ASCII directory for JDK unix-domain sockets
                         (default C:/temp/jdk-uds), used when the user home is not ASCII

Full logs: target/build-logs/<timestamp>-<step>.log
EOF
}

die() {
    echo "build.sh: ERROR: $*" >&2
    exit 2
}

info() {
    echo "build.sh: $*"
}

parse_args() {
    while (($# > 0)); do
        case "$1" in
            --clean) CLEAN_PENDING=true ;;
            --offline) OFFLINE_ARGS=(-o) ;;
            --java-home) [[ $# -ge 2 ]] || die "--java-home needs a directory"; JAVA_HOME_ARG="$2"; shift ;;
            --release-version) [[ $# -ge 2 ]] || die "--release-version needs a value"; RELEASE_VERSION="$2"; shift ;;
            --dev-version) [[ $# -ge 2 ]] || die "--dev-version needs a value"; DEV_VERSION="$2"; shift ;;
            --release-dry-run) RELEASE_DRY_RUN=true ;;
            --dry-run) DRY_RUN=true ;;
            --verbose) VERBOSE=true ;;
            -h | --help) usage; exit 0 ;;
            --) shift; EXTRA_ARGS=("$@"); break ;;
            -*) die "unknown option: $1 (see --help)" ;;
            *)
                [[ " $ALL_STEPS " == *" $1 "* ]] || die "unknown step: $1 (steps: $ALL_STEPS)"
                STEPS+=("$1")
                ;;
        esac
        shift
    done
    ((${#STEPS[@]} > 0)) || { usage >&2; die "no step given"; }
    validate_extra_args
}

validate_extra_args() {
    local arg
    for arg in "${EXTRA_ARGS[@]+"${EXTRA_ARGS[@]}"}"; do
        case "$arg" in
            -s | -gs | --settings* | --global-settings* | -s=* | -gs=*)
                die "extra argument '$arg' would bypass .mvn/settings.xml" ;;
            *javax.net.ssl.*)
                die "extra argument '$arg' sets a javax.net.ssl property; not allowed" ;;
        esac
    done
}

sanitize_environment() {
    unset MAVEN_ARGS MAVEN_OPTS
    export MAVEN_SKIP_RC=true

    local var
    for var in JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS _JAVA_OPTIONS; do
        if [[ "${!var:-}" == *javax.net.ssl.* ]]; then
            die "$var carries javax.net.ssl.* settings; remove them from the environment first"
        fi
    done
    if [[ -f "$ROOT/.mvn/jvm.config" ]] && grep -q 'javax\.net\.ssl\.' "$ROOT/.mvn/jvm.config"; then
        die ".mvn/jvm.config carries javax.net.ssl.* settings"
    fi
    grep -qx -- '--settings=.mvn/settings.xml' "$ROOT/.mvn/maven.config" 2>/dev/null \
        || die ".mvn/maven.config must contain the line --settings=.mvn/settings.xml"

    guard_non_ascii_home
}

# JDK unix-domain sockets fail under a non-ASCII user temp directory on Windows, which breaks
# Spring context start-up in tests. JAVA_TOOL_OPTIONS also reaches forked test JVMs.
guard_non_ascii_home() {
    case "${OSTYPE:-}" in msys* | cygwin* | win32*) ;; *) return 0 ;; esac
    if printf '%s' "${HOME:-}${TEMP:-}${TMP:-}" | LC_ALL=C grep -q '[^ -~]'; then
        local uds="${TS_UDS_TMPDIR:-C:/temp/jdk-uds}"
        mkdir -p "$uds"
        case "${JAVA_TOOL_OPTIONS:-}" in
            *jdk.net.unixdomain.tmpdir*) ;;
            *) export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-Djdk.net.unixdomain.tmpdir=$uds" ;;
        esac
    fi
}

java_major_version() {
    local version
    version="$("$1/bin/java" -version 2>&1 | sed -n 's/.*version "\([^"]*\)".*/\1/p' | head -1)"
    [[ -n "$version" ]] || return 1
    if [[ "$version" == 1.* ]]; then
        version="${version#1.}"
    fi
    echo "${version%%[.+-]*}"
}

resolve_java() {
    local home="${JAVA_HOME_ARG:-${TS_JAVA_HOME:-${JAVA_HOME:-}}}"
    [[ -n "$home" ]] || die "no JDK: pass --java-home or set TS_JAVA_HOME"
    if command -v cygpath >/dev/null 2>&1; then
        home="$(cygpath -u "$home")"
    fi
    [[ -x "$home/bin/java" || -x "$home/bin/java.exe" ]] || die "not a JDK: $home"

    local required actual
    required="$(sed -n 's:.*<repo\.java\.version>\([0-9]*\)</repo\.java\.version>.*:\1:p' "$ROOT/pom.xml" | head -1)"
    [[ -n "$required" ]] || die "cannot read <repo.java.version> from pom.xml"
    actual="$(java_major_version "$home")" || die "cannot read the Java version of $home"
    [[ "$actual" == "$required" ]] \
        || die "JDK $home is Java $actual, the project needs Java $required (use --java-home)"

    export JAVA_HOME="$home"
    export PATH="$home/bin:$PATH"
    info "JDK: Java $actual at $home"
}

resolve_maven() {
    if [[ -f "$ROOT/mvnw" ]]; then
        MVN="./mvnw"
    else
        command -v mvn >/dev/null 2>&1 || die "neither ./mvnw nor mvn on the PATH"
        MVN="mvn"
        info "WARNING: Maven Wrapper missing, using $(command -v mvn)"
    fi
    if ! $DRY_RUN; then
        info "Maven: $("$MVN" -v 2>/dev/null | head -1)"
    fi
}

# --- module consistency -------------------------------------------------------------------

DECLARED_MODULES=()
MISSING_MODULES=()

modules_of() {
    perl -0777 -ne 's/<!--.*?-->//gs; print "$1\n" while /<module>\s*([^<]+?)\s*<\/module>/g' "$1/pom.xml"
}

collect_modules() {
    local dir="$1" module child
    while IFS= read -r module; do
        [[ -n "$module" ]] || continue
        child="${dir%/}/$module"
        child="${child#./}"
        DECLARED_MODULES+=("$child")
        if [[ -f "$ROOT/$child/pom.xml" ]]; then
            collect_modules "$child"
        else
            MISSING_MODULES+=("$child")
        fi
    done < <(cd "$ROOT" && modules_of "$dir")
}

check_modules() {
    info "[check] Maven module consistency"
    DECLARED_MODULES=()
    MISSING_MODULES=()
    collect_modules "."

    local orphans=() dir
    while IFS= read -r dir; do
        [[ -n "$dir" ]] || continue
        if [[ " ${DECLARED_MODULES[*]} " != *" $dir "* ]]; then
            orphans+=("$dir")
        fi
    done < <(cd "$ROOT" && find . -name pom.xml -not -path '*/target/*' -not -path './.git/*' \
                -not -path './.claude/*' | sed -e 's:^\./::' -e 's:/*pom\.xml$::' | sort)

    local failed=false
    for dir in "${MISSING_MODULES[@]+"${MISSING_MODULES[@]}"}"; do
        echo "  declared module without pom.xml: $dir"
        failed=true
    done
    for dir in "${orphans[@]+"${orphans[@]}"}"; do
        echo "  pom.xml not in the reactor (missing <module> entry): $dir"
        failed=true
    done
    if $failed; then
        echo "  module consistency: FAILED"
        return 1
    fi
    echo "  module consistency: OK (${#DECLARED_MODULES[@]} modules)"
}

# --- Maven runs -----------------------------------------------------------------------------

summarize_log() {
    local log="$1"
    grep -E '^\[(INFO|ERROR|WARNING)\] .* (SUCCESS|FAILURE|SKIPPED) \[' "$log" || true
    grep -E '^\[(INFO|ERROR|WARNING)\] Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$' "$log" || true
    grep -E '^\[(INFO|ERROR)\] BUILD (SUCCESS|FAILURE)' "$log" || true
    if grep -q '^\[ERROR\]' "$log"; then
        echo "  first errors:"
        grep -E '^\[ERROR\]' "$log" \
            | grep -v -E '^\[ERROR\] *$|-> \[Help|\[Help [0-9]\]|Re-run Maven|For more information|Please refer to|After correcting|mvn <args> -rf' \
            | head -15 | sed 's/^/    /'
    fi
    if grep -q 'PKIX path building failed' "$log"; then
        echo "  ENVIRONMENT: the JDK does not trust the TLS certificate of the remote repository (PKIX)."
        echo "  The build deliberately uses no machine trust-store setting; resolve this outside the build."
    fi
    echo "  log: $log"
}

run_maven() {
    local label="$1"
    shift
    local goals=("$@")
    if $CLEAN_PENDING; then
        goals=(clean "${goals[@]}")
        CLEAN_PENDING=false
    fi
    local cmd=("$MVN" -B -ntp "${OFFLINE_ARGS[@]+"${OFFLINE_ARGS[@]}"}" "${goals[@]}"
               "${EXTRA_ARGS[@]+"${EXTRA_ARGS[@]}"}")
    info "[$label] ${cmd[*]}"
    $DRY_RUN && return 0

    mkdir -p "$LOG_DIR"
    local log status=0
    log="$LOG_DIR/$(date +%Y%m%d-%H%M%S)-$label.log"
    if $VERBOSE; then
        set +e
        (cd "$ROOT" && "${cmd[@]}") 2>&1 | tee "$log"
        status="${PIPESTATUS[0]}"
        set -e
    else
        (cd "$ROOT" && "${cmd[@]}") >"$log" 2>&1 || status=$?
    fi
    summarize_log "$log"
    return "$status"
}

check_release_preconditions() {
    command -v git >/dev/null 2>&1 || die "release needs git"
    git -C "$ROOT" rev-parse --git-dir >/dev/null 2>&1 || die "release needs a Git repository"
    git -C "$ROOT" symbolic-ref -q HEAD >/dev/null || die "release needs a branch, not a detached HEAD"
    [[ -z "$(git -C "$ROOT" status --porcelain)" ]] || die "release needs a clean working tree"
    [[ -n "$(git -C "$ROOT" config --local user.email || true)" ]] \
        || die "release commits and tags: set the repository-local Git identity first (git config --local)"
    grep -q '<scm>' "$ROOT/pom.xml" \
        || die "release needs an <scm> section in the root pom.xml (maven-release-plugin)"
}

step_release() {
    local args=(-DautoVersionSubmodules=true)
    [[ -n "$RELEASE_VERSION" ]] && args+=("-DreleaseVersion=$RELEASE_VERSION")
    [[ -n "$DEV_VERSION" ]] && args+=("-DdevelopmentVersion=$DEV_VERSION")
    if $RELEASE_DRY_RUN; then
        run_maven release release:prepare -DdryRun=true "${args[@]}"
    else
        $DRY_RUN || check_release_preconditions
        run_maven release release:prepare release:perform -DpushChanges=false -DlocalCheckout=true \
            -Dgoals=install "${args[@]}"
    fi
}

run_step() {
    case "$1" in
        check) check_modules && run_maven check validate ;;
        compile) run_maven compile test-compile ;;
        unit) run_maven unit test ;;
        it) run_maven it verify -Dskip.unit.test=true ;;
        docs) run_maven docs -pl docs generate-resources ;;
        release) step_release ;;
        all) CLEAN_PENDING=false; check_modules && run_maven all clean verify ;;
    esac
}

main() {
    parse_args "$@"
    cd "$ROOT"
    [[ -f pom.xml && -f .mvn/maven.config ]] || die "not the ticket-service root: $ROOT"
    sanitize_environment
    resolve_java
    resolve_maven

    local step started results=() failed=false
    for step in "${STEPS[@]}"; do
        started=$SECONDS
        if run_step "$step"; then
            results+=("$step: OK ($((SECONDS - started)) s)")
        else
            results+=("$step: FAILED ($((SECONDS - started)) s)")
            failed=true
            break
        fi
    done

    echo "build.sh: summary"
    printf '  %s\n' "${results[@]}"
    if $failed; then
        exit 1
    fi
}

main "$@"
