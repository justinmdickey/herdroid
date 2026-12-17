#!/usr/bin/env bash
# The half of docker-gradle.sh that runs inside the build container. Not for use by hand.
#   keep              the container's main process: waits, and ends (which removes the container) when no build ran for IDLE_MIN minutes
#   build <args...>   one Gradle build in the current folder: waits for a free slot, then runs ./gradlew against a warm daemon
set -u
RUN=/run/build
SLOTS=1            # builds at the same time
NEED_MB=4000       # free memory on the machine before a second build may start; the first one always may

if [ "$1" = keep ]; then
  mkdir -p $RUN; touch $RUN/used; for i in $(seq $SLOTS); do touch $RUN/slot$i; done
  # Java takes user.home from /etc/passwd, not HOME. Without this, ~/.m2 (Robolectric) and ~/.android (debug key) miss the volume.
  sed -i "/^[^:]*:[^:]*:${OWNER%:*}:/d" /etc/passwd; echo "builder:x:$OWNER::/home/builder:/bin/bash" >>/etc/passwd
  chown "$OWNER" /home/builder; chown -R "$OWNER" $RUN; touch $RUN/ready
  while sleep 2; do
    idle() { [ -e $RUN/leave ] || [ $(($(date +%s) - $(stat -c %Y $RUN/used))) -ge $((IDLE_MIN * 60)) ]; }
    idle || continue
    busy=
    for i in $(seq $SLOTS); do exec {fd}>$RUN/slot$i; flock -n $fd || busy=1; eval "fd$i=$fd"; done
    [ -z "$busy" ] && idle && exit 0
    for i in $(seq $SLOTS); do eval "exec {fd$i}>&-"; done
  done
fi

shift
told=
while :; do
  for i in $(seq $SLOTS); do
    exec 8>$RUN/slot$i
    flock -n 8 || continue
    # A second build only when the machine has room for it.
    others=0; for j in $(seq $SLOTS); do [ $j = $i ] || flock -n $RUN/slot$j true || others=1; done
    [ $others = 0 ] || [ "$(awk '/MemAvailable/{print int($2/1024)}' /proc/meminfo)" -ge $NEED_MB ] && break 2
    exec 8>&-
  done
  [ -n "$told" ] || { echo "waiting for another build to finish"; told=1; }
  read -r -t 2 _ <&0; [ $? -gt 128 ] || exit 130   # timeout = still wanted, end of stdin = the caller is gone
done

exec 3<&0
./gradlew --console=plain -Dorg.gradle.daemon=true -Dorg.gradle.daemon.idletimeout=600000 \
  -Dorg.gradle.jvmargs='-Xmx3g -XX:MaxMetaspaceSize=1g -XX:+UseG1GC -XX:G1PeriodicGCInterval=30000 -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -Dfile.encoding=UTF-8' \
  -Dorg.gradle.workers.max=6 -Dorg.gradle.parallel=true -Dorg.gradle.caching=true -Dorg.gradle.configuration-cache=true \
  -Pkotlin.incremental=true -PtestForks=4 "$@" 3<&- 8>&- </dev/null &
pid=$!
{ cat <&3 >/dev/null; kill $pid; } 2>/dev/null 8>&- &
watch=$!
wait $pid; rc=$?
kill $watch 2>/dev/null; touch $RUN/used
exit $rc
