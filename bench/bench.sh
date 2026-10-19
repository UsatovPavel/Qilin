#!/bin/bash
# Timing harness for M5 (UCFS vs Spark) and M8 (cfl-idr): 1 warm-up + N measured runs, each in its own JVM.
#   bench/bench.sh <suite> <plan file> <qilin.ucfs install dir> [<cfl-idr bin dir>]
# Plan file: one "<program> <config>" per line (# comments). Programs: qilin.microben.* (-se, JRE 1.6) or antlr|luindex|pmd.
# Configs:
#   spark            Spark (insens) only; its solve time is phase sparkMs
#   typed            UCFS-typed v2                (+ export, typed export, UCFS graph, solve, inject)
#   typed-reduce     UCFS-typed v2 + exact reduction (D17)
#   typed-subset     UCFS-typed v1 (D15)
#   typed-ro, typed-reduce-ro  the same with the UCFS reachability-only storage (D22)
#   plain            UCFS-plain (M3 grammar)
#   idr-<enc>-<g>    cfl-idr, encoding vf|vfpb|heappb, grammar parity|se|parityD (M8)
# Env: REPS (default 5), TIMEOUT (default 3600 s), JAVA_OPTS (default -Xmx16g).
# Output: bench/results/<suite>/raw/<program>/<config>/rep<k>/{stats.json,time.txt,phases.txt}; rep0 = warm-up.
# A failed rep (OOM / timeout / error) ends the series of that (program, config): the outcome is the result.
set -u
HERE=$(cd "$(dirname "$0")" && pwd); Q=$(dirname "$HERE")
SUITE=${1:?suite}; PLAN=${2:?plan}; QBIN=$(cd "${3:?install}" && pwd)/bin/qilin.ucfs; CBIN=${4:-}
[[ -n "$CBIN" ]] && CBIN=$(cd "$CBIN" && pwd)
REPS=${REPS:-5}; TIMEOUT=${TIMEOUT:-3600}
export JAVA_HOME=${JAVA_HOME:-/home/usatovpavel/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2}
export JAVA_OPTS="${JAVA_OPTS:--Xmx16g}"
JRE=$Q/artifact/benchmarks/JREs/jre1.6.0_45; DC=$Q/artifact/benchmarks/dacapo2006; MB=$Q/qilin.microben/build/classes/java/main
declare -A MAIN=([antlr]=dacapo.antlr.Main [luindex]=dacapo.luindex.Main [pmd]=dacapo.pmd.Main)
qargs() {
  if [[ -n "${MAIN[$1]:-}" ]]; then echo "-apppath $DC/$1.jar -libpath $DC/$1-deps.jar -reflectionlog $DC/$1-refl.log -mainclass ${MAIN[$1]} -jre=$JRE -clinit=ONFLY"
  else echo "-apppath $MB -mainclass $1 -se -jre=$JRE -clinit=ONFLY"; fi
}
flags() {
  case $1 in
    spark) echo "--solver=none" ;;
    typed) echo "--solver=typed --inject" ;;
    typed-reduce) echo "--solver=typed --reduce --inject" ;;
    typed-subset) echo "--solver=typed-subset --inject" ;;
    typed-ro) echo "--solver=typed --reach-only --inject" ;;
    typed-reduce-ro) echo "--solver=typed --reduce --reach-only --inject" ;;
    plain) echo "--solver=plain --inject" ;;
    idr-*) local r=${1#idr-}; local enc=${r%-*}; local g=${r##*-}
           echo "--solver=idr --idr-jar=$CBIN/cfl-idr-with-gll-all.jar --idr-encoding=$enc --idr-grammar=$g --idr-set=$([[ $g == parityD ]] && echo ondemand || echo under) --inject" ;;
    *) echo "unknown config $1" >&2; return 1 ;;
  esac
}
grep -v '^\s*#' "$PLAN" | while read -r p c; do
  [[ -z "${p:-}" ]] && continue
  for k in $(seq 0 $REPS); do
    d=$HERE/results/$SUITE/raw/$p/$c/rep$k
    if [[ -f $d/time.txt ]]; then grep -q "exit=0" $d/time.txt && continue || break; fi
    mkdir -p $d
    { cat $(dirname $QBIN)/../VERSION; [[ -n "$CBIN" ]] && cat $CBIN/VERSION; echo "JAVA_OPTS=$JAVA_OPTS host=$(hostname) nproc=$(nproc)"; } > $d/version.txt 2>/dev/null
    echo "$(date +%T) $p $c rep$k" >&2
    /usr/bin/time -v timeout $TIMEOUT $QBIN $(flags $c) --out=$d -- $(qargs $p) > $d/log.full 2> $d/time.txt
    ex=$?; echo "exit=$ex" >> $d/time.txt
    grep -E "^(PHASE|GRAPH)" $d/log.full > $d/phases.txt
    [[ $ex -ne 0 ]] && tail -n 30 $d/log.full > $d/log.tail
    rm -f $d/log.full $d/graph.dot $d/*.out $d/diffs.tsv
    [[ $ex -ne 0 ]] && break
  done
done
