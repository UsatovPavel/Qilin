#!/bin/bash
# M6 D6.1: the Kotlin cfl-idr-with-gll (built on our UCFS) reproduces the repository's saved results on the 11 taint graphs.
#   bench/m6_taint_check.sh [<dir with cfl-idr-with-gll-all.jar and VERSION>]   (default: work/cflidr-bin)
# Compares |R_under| and |R_over| (for parityD: the on-demand count, as in the saved table) with
# cfl-idr-with-gll/benchmark/results/taint/benchmark_results_kotlin.txt. Output: bench/results/m6/taint/; exit 0 iff all equal.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
W=/home/usatovpavel/edu/Diploma_work_Local
BIN=${1:-$W/work/cflidr-bin}
JAVA=${JAVA:-/home/usatovpavel/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2/bin/java}
C=$W/repository/cfl-idr-with-gll
G=$C/benchmark/external-repos/cfl-idr/src/main/taint
OUT=$HERE/results/m6/taint
mkdir -p $OUT
cp $BIN/VERSION $OUT/version.txt
GRAMMARS=${GRAMMARS:-parity parity2 se parityD}
for g in $GRAMMARS; do
  for f in $G/*.dot; do
    b=$(basename $f .dot)
    o=$OUT/$g-$b.out
    [[ -f $o ]] && continue
    /usr/bin/time -f "%e s %M KB" timeout 3600 $JAVA -Xmx16g -Xss64m -jar $BIN/cfl-idr-with-gll-all.jar -q -o $o $f $g > /dev/null 2> $OUT/$g-$b.time || echo "FAILED $g $b" >> $OUT/failures.txt
  done
done
python3 - "$C/benchmark/results/taint/benchmark_results_kotlin.txt" "$OUT" $GRAMMARS <<'PY'
import os, re, sys
saved_file, out, grammars = sys.argv[1], sys.argv[2], sys.argv[3:]
saved = {}
for line in open(saved_file):
    c = [x.strip() for x in line.split("|")]
    if len(c) >= 7 and c[0] in grammars and c[1].endswith(".dot"):
        saved[(c[0], c[1][:-4])] = (int(c[4]), int(c[5]))
bad, n, rows = 0, 0, []
for (g, b), (u, o) in sorted(saved.items()):
    f = os.path.join(out, f"{g}-{b}.out")
    if not os.path.exists(f):
        rows.append(f"{g}\t{b}\tMISSING"); bad += 1; continue
    t = open(f).read()
    mu = int(re.search(r"Under approximation paths: (\d+)", t).group(1))
    mo = int(re.search(r"On-Demand paths: (\d+)" if g == "parityD" else r"Over approximation paths \([^)]*\): (\d+)", t).group(1))
    ok = (mu, mo) == (u, o); n += 1; bad += not ok
    tm = open(os.path.join(out, f"{g}-{b}.time")).read().strip().splitlines()[-1]
    rows.append(f"{g}\t{b}\t{mu}\t{mo}\t{u}\t{o}\t{'OK' if ok else 'DIFF'}\t{tm}")
open(os.path.join(out, "summary.tsv"), "w").write("grammar\tgraph\tunder\tover\tsaved_under\tsaved_over\tstatus\ttime\n" + "\n".join(rows) + "\n")
print("\n".join(rows)); print(f"compared={n} mismatches={bad}")
sys.exit(1 if bad or n == 0 else 0)
PY
