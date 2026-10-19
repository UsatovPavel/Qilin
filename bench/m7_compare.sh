#!/bin/bash
# M7 D7.3: e2e Qilin -> IDR export -> cfl-idr-with-gll -> import -> Qilin metrics, per program and encoding.
#   bench/m7_compare.sh <qilin.ucfs install dir> <cfl-idr bin dir> <p1-file-or-list:a,b> [encodings...]  (default: vf vfpb heappb heapcipb)
# Each run also runs Qilin's 2c (call-site-sensitive) analysis as a second oracle (--cs-oracle=2c).
# Runs per program and encoding: grammar parity (sets under, over; imports over) and parityD (under, on-demand; imports
# on-demand), with the Spark oracle, the Andersen baseline and Qilin's metrics for every set.
# Output: bench/results/m7/raw/<prog>/<enc>-<grammar>/{stats.json,diffs.tsv,pts.tsv,time.txt,phases.txt};
# summary + checks: bench/m7_table.py (exit 1 if a check fails). Limits: -Xmx16g per JVM, 1 h (GOAL §1).
set -u
HERE=$(cd "$(dirname "$0")" && pwd); Q=$(dirname "$HERE")
QBIN=$(cd "${1:?qilin.ucfs install}" && pwd)/bin/qilin.ucfs; CBIN=$(cd "${2:?cfl-idr bin}" && pwd); SET=${3:?programs}; shift 3
ENCS=${@:-vf vfpb heappb heapcipb}
case $SET in list:*) PROGS=$(echo ${SET#list:} | tr ',' ' ') ;; *) PROGS=$(cat $SET) ;; esac
export JAVA_HOME=${JAVA_HOME:-/home/usatovpavel/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2}
export JAVA_OPTS="${JAVA_OPTS:--Xmx16g}"
JRE=$Q/artifact/benchmarks/JREs/jre1.6.0_45; MB=$Q/qilin.microben/build/classes/java/main
for p in $PROGS; do
  for enc in $ENCS; do
    for g in parity parityD; do
      d=$HERE/results/m7/raw/$p/$enc-$g
      [[ -f $d/time.txt ]] && continue
      mkdir -p $d
      { cat $(dirname $QBIN)/../VERSION; cat $CBIN/VERSION; echo "JAVA_OPTS=$JAVA_OPTS"; } > $d/version.txt 2>/dev/null
      set_=$([[ $g == parityD ]] && echo ondemand || echo over)
      echo "$(date +%T) $p $enc $g" >&2
      /usr/bin/time -v timeout 3600 $QBIN --solver=idr --idr-jar=$CBIN/cfl-idr-with-gll-all.jar --idr-encoding=$enc \
        --idr-grammar=$g --idr-set=$set_ --idr-andersen --check-spark --metrics --cs-oracle=2c --dump-pts=$d/pts.tsv --out=$d -- \
        -apppath $MB -mainclass $p -se -jre=$JRE -clinit=ONFLY > $d/log.full 2> $d/time.txt
      echo "exit=$?" >> $d/time.txt
      grep -E "^(PHASE|GRAPH)" $d/log.full > $d/phases.txt
      grep "^STATS" $d/log.full > /dev/null || tail -n 30 $d/log.full > $d/log.tail
      rm -f $d/log.full $d/graph.dot   # the graph is reproducible from the program; keep the map, outputs, stats
    done
  done
done
