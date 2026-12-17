#!/bin/bash
# Draws Claude-style permission dialogs and acts on their menu: up, down, Enter, Esc, digits. Answers go to /tmp/answers on the host.
st(){ printf '\033]7501;state=%s:app=claude%s\033\\' "$1" "$2"; }
ask(){ local sel=1 n=2; st blocked ":kind=permission:msg=$(printf 'Claude needs your permission to use Bash' | base64 -w0)"
 while :; do clear; printf '────────────────────────────────────────────────────────────\n Bash command\n\n'; printf '   %s\n' "$@"; printf '   Tidy the sample project\n\n Do you want to proceed?\n'
  [ $sel = 1 ] && echo ' ❯ 1. Yes' || echo '   1. Yes'; [ $sel = 2 ] && echo ' ❯ 2. No' || echo '   2. No'; printf '\n Esc to cancel · Tab to amend\n'
  IFS= read -rsn1 k; [ "$k" = $'\033' ] && { read -rsn2 -t 0.1 r || { ans=No; break; }; case $r in '[A') sel=1;; '[B') sel=2;; esac; continue; }
  case "$k" in '') [ $sel = 1 ] && ans=Yes || ans=No; break;; 1) ans=Yes; break;; 2) ans=No; break;; esac; done
 st working; echo "$(date +%T) ANSWER $ans : $1" >> /tmp/answers; clear; echo "answered $ans"; sleep 2; }
ask 'cd /srv/sample' 'rm -rf build/cache' './gradlew test'
st blocked ":kind=question:msg=$(printf 'Which branch should I use?' | base64 -w0)"; clear; echo 'Which branch should I use?'
trap 'echo "$(date +%T) INTERRUPTED" >> /tmp/answers; st idle' INT
read -r x; read -r y; sleep 3600
