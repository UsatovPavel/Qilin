#!/bin/bash
# M13 queue: bench/rsm_queue.sh <program> <design>... — runs each design once (with --profile), skips finished ones
set -u
HERE=$(cd "$(dirname "$0")" && pwd); P=$1; shift
for dsg in "$@"; do
  t=$HERE/results/rsm/$P/$dsg${SFX:-}/time.txt
  [[ -f $t ]] && grep -q "exit=" $t && continue
  bash $HERE/rsm_run.sh $P "$dsg${SFX:-}" --solver=rsm --rsm=$dsg --reduce --reach-only --profile
done
