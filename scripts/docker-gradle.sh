#!/usr/bin/env bash
# Run Gradle on this machine inside the CI toolchain image (ci/Dockerfile: the image release.yml uses, plus ci/setup.sh).
# Needs only Docker. Output lands in app/build/ as with a plain ./gradlew.
#   scripts/docker-gradle.sh                                          (testDebugUnitTest assembleRelease)
#   scripts/docker-gradle.sh testDebugUnitTest --tests '*SpacesTest'  (any Gradle arguments)
# Env: GRADLE_VOLUME (android-gradle-home, the Gradle cache and debug key)  MEM (8g)  CPUS (8)
# No signing key is passed in: release APKs come out unsigned.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
VOLUME="${GRADLE_VOLUME:-android-gradle-home}"
IMAGE="android-ci:$(cat ci/Dockerfile ci/setup.sh | sha256sum | cut -c1-12)"   # rebuilt only when the toolchain files change
OWNER="$(id -u):$(id -g)"
[ $# -gt 0 ] || set -- testDebugUnitTest assembleRelease

docker image inspect "$IMAGE" >/dev/null 2>&1 || docker build -t "$IMAGE" ci
if ! docker volume inspect "$VOLUME" >/dev/null 2>&1; then
  docker volume create "$VOLUME" >/dev/null
  docker run --rm --user 0:0 -v "$VOLUME":/h "$IMAGE" chown "$OWNER" /h
fi
# One build at a time: two containers cannot share the Gradle cache, and two builds need too much memory. Held until Gradle ends.
if command -v flock >/dev/null; then
  exec 9>"${TMPDIR:-/tmp}/docker-gradle-$(id -u).lock"
  flock -n 9 || { echo "waiting for another build to finish"; flock 9; }
fi
# Java takes user.home from /etc/passwd, not HOME: without the override ~/.m2 (Robolectric's Android jars) and ~/.android (debug key) are lost.
exec docker run --rm --init --memory="${MEM:-8g}" --cpus="${CPUS:-8}" --user "$OWNER" \
  -e HOME=/home/builder -e GRADLE_USER_HOME=/home/builder/.gradle -e JAVA_TOOL_OPTIONS=-Duser.home=/home/builder -v "$VOLUME":/home/builder -v "$PWD":/work -w /work "$IMAGE" \
  ./gradlew -Dorg.gradle.jvmargs='-Xmx4g -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8' \
  -Dorg.gradle.workers.max=4 -Dorg.gradle.parallel=true -Dorg.gradle.caching=true "$@"
