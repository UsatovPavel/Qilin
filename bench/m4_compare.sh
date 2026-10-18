#!/bin/bash
# M4: UCFS (typed / plain + ablations) vs Spark on the same exported CI graph, per program.
#   bench/m4_compare.sh <qilin.ucfs install dir> <p1|p2|list:prog1,prog2> <mode>...
#   modes: none | typed | typed-reduce | typed-ro | typed-reduce-ro (ro = UCFS reachability-only storage) | plain | classify | typed-no<FILTER> (e.g. typed-noDISPATCH: one Spark filter off)
#   (classify = UCFS-plain + typed with each single Spark filter off, all in one JVM;
#    classify-noplain = the same without the M3-grammar plain solve and with the reachability-only storage, for
#    JRE-scale programs where plain OOMs, D3.5, D22)
# Output: bench/results/m4/raw/<prog>/<mode>/{stats.json,diffs.tsv,time.txt,log.tail}; already finished
# runs are skipped (delete the directory to rerun). Limits (GOAL §1, D13): -Xmx16g, 1 h, one analysis at a time,
# waits until >= 20 GB RAM are available. Aggregate with bench/m4_table.py.
set -u
HERE=$(cd "$(dirname "$0")" && pwd); Q=$(dirname "$HERE")
BIN=$(cd "${1:?install dir}" && pwd)/bin/qilin.ucfs; SET=${2:?set}; shift 2
export JAVA_HOME=${JAVA_HOME:-/home/usatovpavel/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2}
export JAVA_OPTS="${JAVA_OPTS:--Xmx16g}"
TIMEOUT=${TIMEOUT:-3600}
JRE=$Q/artifact/benchmarks/JREs/jre1.6.0_45
DC=$Q/artifact/benchmarks/dacapo2006
MB=$Q/qilin.microben/build/classes/java/main
declare -A MAIN=([antlr]=dacapo.antlr.Main [luindex]=dacapo.luindex.Main [pmd]=dacapo.pmd.Main)

p1() { (cd $Q/qilin.microben/src && grep -rl "static void main" qilin/microben/core --include=*.java | sed 's|\.java$||; s|/|.|g' | sort); }
case $SET in
  p1) PROGS=$(p1) ;;
  p2) PROGS="antlr luindex" ;;
  list:*) PROGS=$(echo ${SET#list:} | tr ',' ' ') ;;
  file:*) PROGS=$(cat ${SET#file:}) ;;
  *) echo "unknown set $SET"; exit 2 ;;
esac

qargs() {
  local p=$1
  if [[ -n "${MAIN[$p]:-}" ]]; then
    echo "-apppath $DC/$p.jar -libpath $DC/$p-deps.jar -reflectionlog $DC/$p-refl.log -mainclass ${MAIN[$p]} -jre=$JRE -clinit=ONFLY"
  else
    echo "-apppath $MB -mainclass $p -se -jre=$JRE -clinit=ONFLY"
  fi
}

waitmem() {
  for i in $(seq 1 120); do
    avail=$(free -g | awk '/^Mem:/{print $7}')
    [[ $avail -ge 20 ]] && return 0
    echo "waiting for memory: ${avail} GB available" >&2; sleep 60
  done
  return 1
}

for p in $PROGS; do
  for m in "$@"; do
    d=$HERE/results/m4/raw/$p/$m
    [[ -f $d/time.txt ]] && continue
    mkdir -p $d
    waitmem || { echo "no memory" > $d/time.txt; continue; }
    case $m in
      none) flags="--solver=none --metrics" ;;
      typed-reduce) flags="--solver=typed --reduce --check-spark --metrics" ;;
      typed-ro) flags="--solver=typed --reach-only --check-spark --metrics" ;;
      typed-reduce-ro) flags="--solver=typed --reduce --reach-only --check-spark --metrics" ;;
      typed-no*) flags="--solver=typed --off=${m#typed-no} --reduce --reach-only --check-spark" ;;
      classify) flags="--solver=classify --reduce --check-spark --metrics" ;;
      classify-noplain) flags="--solver=classify --reduce --reach-only --skip-m3plain --check-spark" ;;
      *) flags="--solver=$m --check-spark --metrics" ;;
    esac
    echo "$(date +%T) $p $m" >&2
    cat "$(dirname "$BIN")/../VERSION" > $d/version.txt 2>/dev/null; echo "JAVA_OPTS=$JAVA_OPTS TIMEOUT=$TIMEOUT" >> $d/version.txt
    /usr/bin/time -v timeout $TIMEOUT $BIN $flags --out=$d -- $(qargs $p) > $d/log.full 2> $d/time.txt
    echo "exit=$?" >> $d/time.txt
    grep -E "^(PHASE|GRAPH)" $d/log.full > $d/phases.txt
    grep "^STATS" $d/log.full > /dev/null || tail -n 30 $d/log.full > $d/log.tail
    tail -n 5 $d/log.full >> $d/log.tail; rm -f $d/log.full
  done
done
