#!/bin/bash
# An agent in a git folder with a changed, a new, a deleted and an executable file, and links in its output: for Changes and tappable links.
R=/home/tester/sample; mkdir -p "$R"; cd "$R" || exit 1
if [ ! -d .git ]; then git init -q -b main; git config user.name tester; git config user.email tester@example.com
  printf 'fun total(a: Int) = a\n' > Total.kt; echo old > gone.txt; git add -A; git commit -qm start; fi
printf 'fun total(a: Int, b: Int) = a + b\n' > Total.kt; rm -f gone.txt; printf '#!/bin/sh\necho hi\n' > 'run me.sh'; chmod +x 'run me.sh'
printf '\033]7501;state=idle:app=claude\033\\'
echo 'See https://example.com/docs and http://example.com/plain'
printf '\033]8;;https://example.org/elsewhere\033\\https://example.com\033]8;;\033\\ is a label that lies\n'
echo 'Other agents: t1'; while read -r _; do :; done
