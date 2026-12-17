#!/usr/bin/env bash
# Prints the unit tests that fit what changed since main (commits, edits and new files), one --tests pattern per line, or ALL.
# Used by "docker-gradle.sh quick". A guess made to be fast: it finds tests that name something declared in a changed file, not tests that
# reach it through other code. The full run is the check before a merge.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
T=app/src/test/java
main="$(git rev-parse -q --verify main || git rev-parse origin/main)"
changed="$({ git diff --name-only "$(git merge-base HEAD "$main")"; git ls-files -o --exclude-standard; } | sort -u)"

names() {   # what other files can call this one by: its file name and its public or internal top-level declarations
  basename "$1" .kt
  [ ! -f "$1" ] || sed -nE '/^(@[A-Za-z(".)]+ )*([a-z]+ )*private /d
    s/^(@[^ ]+ )*([a-z]+ )*(class|interface|object|typealias) ([A-Za-z0-9_]+).*/\4/p
    s/^(@[^ ]+ )*([a-z]+ )*(fun|val|var) (<[^>]*> )?([A-Za-z0-9_<>?]+\.)*([A-Za-z0-9_]+).*/\6/p' "$1"
}
out="RepoHygieneTest"   # cheap, and reads every source file
while read -r f; do
  case "$f" in
    "") ;;
    $T/*Test.kt) [ ! -f "$f" ] || out+=$'\n'"$(basename "$f" .kt)" ;;
    $T/*.kt | app/src/main/java/*.kt)
      hits="$(names "$f" | sort -u | grep -rlwFf - $T --include='*Test.kt' || true)"
      [ -z "$hits" ] || out+=$'\n'"$(xargs -n1 basename -s .kt <<<"$hits")"
      case "$f" in */ui/*) out+=$'\n'"$(grep -rlE '\bshot\(' $T --include='*Test.kt' | xargs -n1 basename -s .kt)" ;; esac ;;   # screens
    app/src/test/screenshots/*) out+=$'\n'"$(grep -rlE '\bshot\(' $T --include='*Test.kt' | xargs -n1 basename -s .kt)" ;;
    CHANGELOG.md | RELEASE_NOTES.md) out+=$'\n'ReleaseNotesTest ;;
    *.md | docs/* | scripts/* | ci/* | .github/* | .claude/* | LICENSE | .gitignore) ;;
    *) echo ALL; exit 0 ;;   # resources, manifest, build files, fixtures: anything can depend on them
  esac
done <<<"$changed"
sort -u <<<"$out" | sed 's/^/*./'
