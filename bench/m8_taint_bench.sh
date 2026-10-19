#!/bin/bash
# M8: timing of cfl-idr-with-gll (our UCFS build) on the 11 taint graphs of the repository: 1 warm-up + REPS runs per
# (graph, grammar), each a separate JVM (-Xmx16g, timeout 1 h). Output: bench/results/m8/taint/raw/<grammar>-<graph>/rep<k>.{out,time}
#   bench/m8_taint_bench.sh [<cfl-idr bin dir>]      env: REPS (5), GRAMMARS ("parity parity2 se parityD")
# Summary: python3 bench/m8_table.py taint
set -u
HERE=$(cd "$(dirname "$0")" && pwd); W=/home/usatovpavel/edu/Diploma_work_Local
BIN=${1:-$W/work/cflidr-bin}; REPS=${REPS:-5}; GRAMMARS=${GRAMMARS:-parity parity2 se parityD}
JAVA=${JAVA:-/home/usatovpavel/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2/bin/java}
G=$W/repository/cfl-idr-with-gll/benchmark/external-repos/cfl-idr/src/main/taint
for g in $GRAMMARS; do
  for f in $G/*.dot; do
    b=$(basename $f .dot); d=$HERE/results/m8/taint/raw/$g-$b; mkdir -p $d
    cp $BIN/VERSION $d/version.txt
    for k in $(seq 0 $REPS); do
      [[ -f $d/rep$k.time ]] && { grep -q "exit=0" $d/rep$k.time && continue || break; }
      /usr/bin/time -v timeout 3600 $JAVA -Xmx16g -Xss64m -jar $BIN/cfl-idr-with-gll-all.jar -q -o $d/rep$k.out $f $g > /dev/null 2> $d/rep$k.time
      ex=$?; echo "exit=$ex" >> $d/rep$k.time; [[ $k -gt 0 ]] && rm -f $d/rep$k.out   # keep the warm-up output only
      [[ $ex -ne 0 ]] && break
    done
  done
done
