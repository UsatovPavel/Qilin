#!/bin/bash
# Fixed commands only. Git sees generated file names and receives patch text through stdin.
set -euo pipefail
export LC_ALL=C
case "$1" in
  stat) exec git -c core.hooksPath=/dev/null apply --numstat --whitespace=nowarn - ;;
  reverse) exec git -c core.hooksPath=/dev/null apply --reverse --check --whitespace=nowarn - ;;
  *) exit 64 ;;
esac
