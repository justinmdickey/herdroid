#!/usr/bin/env bash
# A throwaway Herdr host in Docker for the app to connect to. Never a real machine.
#   host.sh start                  build and start it (takes the herdr-core binary of this machine; git is in it for the Changes screen)
#   host.sh connect                add it in the app: run install.sh first. Installs the app's own key on it and checks the host key
#   host.sh agent <name> <script>  start scripts/gate/agents/<script> as an agent, replacing one of that name
#   host.sh stop                   remove the container and its image
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
cd "$ROOT/scripts/gate"
case "${1:-}" in
  start)
    D="$(mktemp -d)"; cp Dockerfile "$D/"; cp "$(readlink -f "$(command -v herdr-core)")" "$D/herdr-core"
    docker build -q -t herdroid-gate-host "$D" >/dev/null
    docker run -d --name "$HOST" -p "127.0.0.1:$PORT:22" --cap-add NET_ADMIN herdroid-gate-host >/dev/null && echo "$HOST is up on port $PORT" ;;
  agent)
    docker cp -q "agents/$3" "$HOST:/usr/local/bin/claude-$3"   # the program name starts with claude: the app reads its screen as Claude Code's
    on "hc kill $2 >/dev/null 2>&1; mkdir -p sample; hc run --bg --no-parent --cwd /home/tester/sample --name $2 /usr/local/bin/claude-$3 >/dev/null" ;;
  connect)
    tap "Add a machine"; sleep 2
    K="$(list | grep -oE 'ssh-ed25519 [A-Za-z0-9+/=]+' || true)"; [ -n "$K" ] || { echo "no key on the screen: the app is not on the empty Spaces tab"; exit 1; }
    docker exec "$HOST" bash -c "install -d -m700 -o tester -g tester /home/tester/.ssh; echo '$K' > /home/tester/.ssh/authorized_keys; chown tester:tester /home/tester/.ssh/authorized_keys; chmod 600 /home/tester/.ssh/authorized_keys"
    emu tap 540 456; sleep 1; typed gatebox; key BACK
    tap Host; typed "10.0.2.2:$PORT"; key BACK
    tap User; typed tester; key BACK
    tap Continue; sleep 4
    real="$(docker exec "$HOST" ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub | awk '{print $2}')"
    list | grep -qF "$real" || { echo "the app does not show the host key $real"; list; exit 1; }
    tap "Trust and continue"; sleep 5; tap Save; sleep 4; list | head -12 ;;
  stop) docker rm -f "$HOST" >/dev/null 2>&1 || true; docker rmi herdroid-gate-host >/dev/null 2>&1 || true; echo "removed" ;;
  *) sed -n 2,7p "$0"; exit 2 ;;
esac
