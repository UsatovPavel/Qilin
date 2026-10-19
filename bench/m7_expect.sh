#!/bin/bash
# M7 D7.1 acceptance: known facts of the three IDR encodings on micro-benchmarks (R_under, grammar parity).
#   bench/m7_expect.sh <qilin.ucfs install dir> <cfl-idr bin dir>
# heapcipb (D25) must keep every heappb fact here.
# ReturnValue1: main.b ∋ O1 (via parameter and return)            -> vf yes, vfpb yes, heappb yes
# ReturnValue3: main.b ∋ new Object@id (returned from the callee)  -> vf no,  vfpb yes, heappb yes
#               main.x = a.f ∋ new Object@id (stored in id via alias) -> vf no, vfpb no,  heappb yes
set -u
HERE=$(cd "$(dirname "$0")" && pwd); Q=$(dirname "$HERE")
QBIN=$(cd "${1:?qilin.ucfs install}" && pwd)/bin/qilin.ucfs; CBIN=$(cd "${2:?cfl-idr bin}" && pwd)
export JAVA_HOME=${JAVA_HOME:-/home/usatovpavel/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2}
export JAVA_OPTS="${JAVA_OPTS:--Xmx4g}"
JRE=$Q/artifact/benchmarks/JREs/jre1.6.0_45; MB=$Q/qilin.microben/build/classes/java/main
OUT=$HERE/results/m7/expect; rm -rf $OUT; mkdir -p $OUT
for p in ReturnValue1 ReturnValue3; do
  for enc in vf vfpb heappb heapcipb; do
    d=$OUT/$p-$enc
    $QBIN --solver=idr --idr-jar=$CBIN/cfl-idr-with-gll-all.jar --idr-encoding=$enc --idr-grammar=parity --idr-set=under \
      --dump-pts=$d.pts.tsv --out=$d -- -apppath $MB -mainclass qilin.microben.core.assign.$p -se -jre=$JRE -clinit=ONFLY \
      > $d.log 2>&1 || echo "run failed: $p $enc (see $d.log)"
  done
done
python3 - "$OUT" <<'PY'
import os, sys
out = sys.argv[1]
M = "qilin.microben.core.assign."
def facts(p, enc):
    d = os.path.join(out, f"{p}-{enc}")
    if not os.path.exists(d + ".pts.tsv") or not os.path.exists(os.path.join(d, "graph.map.tsv")): return None
    desc = {}
    for line in open(os.path.join(d, "graph.map.tsv")).read().splitlines()[1:]:
        i, k, n = line.split("\t", 2); desc[int(i)] = n
    return {(desc[int(v)], desc[int(o)]) for v, o in (l.split("\t") for l in open(d + ".pts.tsv").read().splitlines() if l)}
main1 = f"<{M}ReturnValue1: void main(java.lang.String[])>"
main3 = f"<{M}ReturnValue3: void main(java.lang.String[])>"
id3 = f"<{M}ReturnValue3: java.lang.Object id({M}ReturnValue3$A)>"
cases = [
    ("ReturnValue1", f"var[b]@{main1}", f"alloc[new java.lang.Object]@{main1}", {"vf": True, "vfpb": True, "heappb": True, "heapcipb": True}),
    ("ReturnValue3", f"var[b]@{main3}", f"alloc[new java.lang.Object]@{id3}", {"vf": False, "vfpb": True, "heappb": True, "heapcipb": True}),
    ("ReturnValue3", f"var[x]@{main3}", f"alloc[new java.lang.Object]@{id3}", {"vf": False, "vfpb": False, "heappb": True, "heapcipb": True}),
]
bad = 0
for p, var, obj, exp in cases:
    for enc, want in exp.items():
        f = facts(p, enc)
        got = None if f is None else (var, obj) in f
        ok = got == want; bad += not ok
        print(f"{'OK ' if ok else 'BAD'} {p} {enc}: {var.split('@')[0]} ∋ {obj.split('@')[0]}@{obj.split('@')[1].split(':')[1][:20]}  want={want} got={got}")
print("mismatches:", bad)
sys.exit(1 if bad else 0)
PY
