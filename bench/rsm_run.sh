#!/bin/bash
# M13: one run of a hand-built RSM design (qilin.ucfs --solver=rsm) with the Spark check.
#   bench/rsm_run.sh <program> <tag> <qilin.ucfs flags...>
# program: qilin.microben.* (-se) or antlr|luindex|pmd. Output: bench/results/rsm/<program>/<tag>/{log,time.txt,phases.txt}
# Same JVM settings as M5 (-Xmx16g, 1 h); sleep is inhibited for the duration of the run.
set -u
HERE=$(cd "$(dirname "$0")" && pwd); Q=$(dirname "$HERE")
P=$1; TAG=$2; shift 2
export JAVA_HOME=/home/usatovpavel/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2
export JAVA_OPTS="${JAVA_OPTS:--Xmx16g}"
# run from a frozen copy of the install (a rebuild during a run must not replace the jars it uses)
SNAP=/home/usatovpavel/edu/Diploma_work_Local/work/m13-bin/$(git -C $Q rev-parse --short HEAD)-$(date +%s%N | cut -c1-13)
mkdir -p $SNAP && cp -r $Q/qilin.ucfs/build/install/qilin.ucfs/. $SNAP/
BIN=$SNAP/bin/qilin.ucfs
JRE=$Q/artifact/benchmarks/JREs/jre1.6.0_45; DC=$Q/artifact/benchmarks/dacapo2006; MB=$Q/qilin.microben/build/classes/java/main
declare -A MAIN=([antlr]=dacapo.antlr.Main [luindex]=dacapo.luindex.Main [pmd]=dacapo.pmd.Main)
if [[ -n "${MAIN[$P]:-}" ]]; then QA="-apppath $DC/$P.jar -libpath $DC/$P-deps.jar -reflectionlog $DC/$P-refl.log -mainclass ${MAIN[$P]} -jre=$JRE -clinit=ONFLY"
else QA="-apppath $MB -mainclass $P -se -jre=$JRE -clinit=ONFLY"; fi
D=$HERE/results/rsm/$P/$TAG; mkdir -p $D
echo "$(git -C $Q rev-parse --short HEAD) UCFS $(git -C $Q/../UCFS rev-parse --short HEAD) JAVA_OPTS=$JAVA_OPTS flags=$*" > $D/version.txt
systemd-inhibit --what=sleep:idle:handle-lid-switch --who=rsm-m13 --why=benchmark \
  /usr/bin/time -v timeout ${TIMEOUT:-3600} $BIN "$@" --check-spark --out=$D -- $QA > $D/log 2> $D/time.txt
echo "exit=$?" >> $D/time.txt
grep -E "^(PHASE|GRAPH|PROFILE)" $D/log > $D/phases.txt
rm -f $D/graph.dot $D/*.out $D/diffs.tsv
s=$(ls $D/*.json 2>/dev/null | head -1)
printf "%s %s: %s wall=%s rss=%sMB solve=%s oracle=%s\n" "$P" "$TAG" "$(grep -o 'exit=[0-9]*' $D/time.txt)" \
  "$(grep -h Elapsed $D/time.txt | awk '{print $NF}')" "$(grep -h 'Maximum resident' $D/time.txt | awk '{print int($NF/1024)}')" \
  "$(grep -ho 'ucfsSolveMs=[0-9]*' $D/phases.txt | tail -1)" \
  "$( [[ -n "$s" ]] && python3 -c "import json,sys; d=json.load(open('$s')); print({k:v for k,v in d.items() if k.startswith('oracle_') and k in ('oracle_varsEqual','oracle_varsCompared','oracle_missingPairs','oracle_extraPairs','oracle_varsDiffer')})" )"

# the frozen copy of the install is not needed after the run
rm -rf "$SNAP"
