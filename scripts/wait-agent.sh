#!/usr/bin/env bash
# Waits until one of the named Herdr agents stops working (done, idle, or blocked on a prompt) and says which. Gives up after 55 minutes.
#   scripts/wait-agent.sh <name>...
state() { hc get "$1" 2>/dev/null | python3 -c "import json,sys; d=json.load(sys.stdin); print(((d.get('terminal',d)).get('status') or {}).get('state'))" 2>/dev/null; }
sleep 60; end=$((SECONDS+3300))
while [ $SECONDS -lt $end ]; do
  for t in "$@"; do
    case "$(state "$t")" in working|"") ;; *) sleep 15; s="$(state "$t")"; [ "$s" = working ] || { echo "$t is $s"; exit 0; } ;; esac
  done; sleep 20
done; echo "still working after 55 minutes"
