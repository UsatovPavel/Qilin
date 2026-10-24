#!/bin/bash
# M13 repeats: bench/rsm_reps.sh <program> <reps> <design>... — round-robin over designs, tag <design>@r<k>, no profile
set -u
HERE=$(cd "$(dirname "$0")" && pwd); P=$1; R=$2; shift 2
for k in $(seq 1 $R); do
  for dsg in "$@"; do
    t=$HERE/results/rsm/$P/$dsg@${PFX:-r}$k/time.txt
    [[ -f $t ]] && grep -q "exit=" $t && continue
    bash $HERE/rsm_run.sh $P "$dsg@${PFX:-r}$k" --solver=rsm --rsm=$dsg --reduce --reach-only
  done
done
