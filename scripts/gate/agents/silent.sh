#!/bin/bash
# An agent that reports no status: only its screen shows that it waits.
clear; echo "working on it"; read -rsn1 _   # any key: show the prompt
clear; printf ' Bash command\n\n   make deploy-sample\n   Deploy the sample\n\n Do you want to proceed?\n \xe2\x9d\xaf 1. Yes\n   2. No\n\n Esc to cancel\n'
read -rsn1 k; clear; echo "got [$k]"; sleep 3600
