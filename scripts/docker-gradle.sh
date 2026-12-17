#!/usr/bin/env bash
# Run Gradle on this machine inside the CI toolchain image (ci/Dockerfile: the image release.yml uses, plus ci/setup.sh).
# Needs only Docker. Output lands in app/build/ as with a plain ./gradlew. Release APKs come out unsigned: no key is passed in.
#   scripts/docker-gradle.sh                         full: every test, really run, screenshots checked, debug and minified release APKs
#   scripts/docker-gradle.sh quick                   while iterating: compile, then the tests that fit what changed since main
#   scripts/docker-gradle.sh quick '*SpacesTest'     compile, then these tests
#   scripts/docker-gradle.sh <any Gradle arguments>
# All worktrees share one container (scripts/docker-gradle-inner.sh) with warm Gradle daemons. It starts by itself, stops when idle.
# Env, read when the container starts: MEM (10g)  CPUS (12)  IDLE_MIN (15)  BUILD_ROOT (the folder that holds all worktrees)
#      GRADLE_VOLUME (android-gradle-shared: Gradle cache, Robolectric jars, debug key)
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
TREE="$(pwd -P)"
NAME="android-gradle-build"
VOLUME="${GRADLE_VOLUME:-android-gradle-shared}"
IMAGE="android-ci:$(cat ci/Dockerfile ci/setup.sh | sha256sum | cut -c1-12)"   # rebuilt only when the toolchain files change
OWNER="$(id -u):$(id -g)"

ARGS=()
case "${1:-full}" in
  full) ARGS=(testDebugUnitTest --rerun assembleDebug assembleRelease -Proborazzi.test.verify=true) ;;
  quick)
    shift
    ARGS=(testDebugUnitTest -Proborazzi.test.verify=true)
    [ $# -gt 0 ] || { picked="$(scripts/tests-for-change.sh)"; mapfile -t found <<<"$picked"; set -- "${found[@]}"; }
    if [ "$1" = ALL ]; then echo "quick: running all tests"; else
      echo "quick: $*"
      for t in "$@"; do ARGS+=(--tests "$t"); done
    fi ;;
  *) ARGS=("$@") ;;
esac

# The folder above the main checkout: worktrees beside it or inside it are all visible in the container, at the same path as here.
ROOT="${BUILD_ROOT:-$(dirname "$(dirname "$(git rev-parse --path-format=absolute --git-common-dir)")")}"
ROOT="$(cd "$ROOT" && pwd -P)"
case "$TREE/" in "$ROOT"/*) ;; *) echo "$TREE is outside $ROOT: put worktrees beside the main checkout, or set BUILD_ROOT" >&2; exit 1 ;; esac

docker image inspect "$IMAGE" >/dev/null 2>&1 || docker build -t "$IMAGE" ci

# Branches from before the shared container run one build at a time behind this lock. Share it, so theirs and ours never overlap.
if command -v flock >/dev/null; then
  exec 9>"${TMPDIR:-/tmp}/docker-gradle-$(id -u).lock"
  flock -sn 9 || { echo "waiting for another build to finish"; flock -s 9; }
fi

# Make sure the container runs. One at a time, so two callers do not both create it.
ensure() (
  if command -v flock >/dev/null; then exec 7>"${TMPDIR:-/tmp}/$NAME-$(id -u).lock"; flock 7; fi
  want="$IMAGE $ROOT $VOLUME"; told=
  while have="$(docker inspect -f '{{.State.Running}} {{index .Config.Labels "setup"}}' "$NAME" 2>/dev/null)"; do
    # Touching "used" moves the idle deadline, so the container cannot stop between this check and the build.
    [ "$have" = "true $want" ] && docker exec "$NAME" sh -c '[ ! -e /run/build/leave ] && touch /run/build/used' 2>/dev/null && return 0
    # Another toolchain or folder: only one container may use the cache, so wait until that one is free and replace it.
    if [ "${have#true }" != "$want" ]; then
      [ -n "$told" ] || { echo "waiting for a build container with another setup to finish"; told=1; }
      docker exec "$NAME" touch /run/build/leave 2>/dev/null || true
    fi
    sleep 1
  done
  docker run -d --rm --init --name "$NAME" --label "setup=$want" --memory="${MEM:-10g}" --memory-swap="${MEM:-10g}" --cpus="${CPUS:-12}" \
    -e OWNER="$OWNER" -e IDLE_MIN="${IDLE_MIN:-15}" -v "$VOLUME":/home/builder -v "$ROOT":"$ROOT" \
    --entrypoint bash "$IMAGE" -c "$(cat scripts/docker-gradle-inner.sh)" keeper keep >/dev/null
  until docker exec "$NAME" test -e /run/build/ready 2>/dev/null; do sleep 0.2; done
)
ensure

# Killing this script must stop the build too. Docker does not pass that on, so the inner script watches its stdin, which ends with us.
exec docker exec -i --user "$OWNER" -e HOME=/home/builder -w "$TREE" "$NAME" bash -c "$(cat scripts/docker-gradle-inner.sh)" build build "${ARGS[@]}" \
  < <(exec 2>/dev/null; while kill -0 $$; do sleep 1; done)
