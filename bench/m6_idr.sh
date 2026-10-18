#!/bin/bash
# M6 D6.3/D6.4: CI graph exported from Qilin -> cfl-idr-with-gll (interleaved Dyck) -> checks on the pair sets.
#   bench/m6_idr.sh <qilin.ucfs install dir> <cfl-idr bin dir> <prog1,prog2,...> [grammars...]   (default: parity parityD se)
# Per program, in bench/results/m6/qilin/<prog>/: graph.dot + graph.map.tsv (export), andersen.tsv (worklist Andersen
# on the same CI graph, "var<TAB>alloc"), <g>.out (cfl-idr with -under-paths), <g>.time, stats.json (export), check.json.
# Checks (exit 1 if violated or if a requested grammar produced no output): R_under ⊆ R_over (parity, se),
# R_under ⊆ on-demand ⊆ R_over(parity) (parityD; needs parity in the same run).
# Observation (D6.4, not a check): (alloc, var) pairs of R_under / R_over vs Andersen.
# CHECK_ONLY=1 re-evaluates the checks on existing outputs without running anything.
# BASELINE=none skips the Andersen baseline (JRE-scale programs, where it does not fit, D3.5). Limits: -Xmx16g, 1 h (GOAL §1).
set -u
HERE=$(cd "$(dirname "$0")" && pwd); Q=$(dirname "$HERE")
QBIN=$(cd "${1:?qilin.ucfs install}" && pwd)/bin/qilin.ucfs; CBIN=$(cd "${2:?cfl-idr bin}" && pwd); PROGS=${3:?programs}; shift 3
GRAMMARS=${@:-parity parityD se}
export JAVA_HOME=${JAVA_HOME:-/home/usatovpavel/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2}
export JAVA_OPTS="-Xmx16g"
JRE=$Q/artifact/benchmarks/JREs/jre1.6.0_45; MB=$Q/qilin.microben/build/classes/java/main
rc=0
for p in $(echo $PROGS | tr ',' ' '); do
  d=$HERE/results/m6/qilin/$p; mkdir -p $d
  { cat $(dirname $QBIN)/../VERSION; cat $CBIN/VERSION; } > $d/version.txt 2>/dev/null
  if [[ -z "${CHECK_ONLY:-}" && ! -f $d/graph.map.tsv ]]; then
    /usr/bin/time -f "%e s %M KB" timeout 3600 $QBIN --solver=${BASELINE:-ref} --export-idr=$d/graph.dot --dump-pts=$d/andersen.tsv --out=$d -- \
      -apppath $MB -mainclass $p -se -jre=$JRE -clinit=ONFLY > $d/export.log 2> $d/export.time || { echo "export failed: $p"; rc=1; continue; }
    grep -E "^(PHASE|GRAPH)" $d/export.log > $d/phases.txt; rm -f $d/export.log
  fi
  for g in $GRAMMARS; do
    [[ -f $d/$g.out || -n "${CHECK_ONLY:-}" ]] && continue
    /usr/bin/time -f "%e s %M KB" timeout 3600 $JAVA_HOME/bin/java -Xmx16g -Xss64m -jar $CBIN/cfl-idr-with-gll-all.jar \
      -under-paths -o $d/$g.out $d/graph.dot $g > /dev/null 2> $d/$g.time || echo "cfl-idr failed: $p $g (see $d/$g.time)"
  done
  python3 - "$d" $GRAMMARS <<'PY' || rc=1
import json, os, re, sys
d, requested = sys.argv[1], sys.argv[2:]
def section(text, header):
    """pairs listed after a header line, until the next blank line"""
    if header not in text: return None
    out = set()
    for line in text.split(header, 1)[1].split("\n")[1:]:
        if not line.strip(): break
        a, b = line.split(); out.add((int(a), int(b)))
    return out
res, ok = {}, True
for g in requested:
    f = os.path.join(d, f"{g}.out")
    if not os.path.exists(f) or os.path.getsize(f) == 0:
        res[g] = "missing/failed"; ok = False; continue   # a requested run without output fails the check
    t = open(f).read()
    under = section(t, "Under approximation path list:")
    over = None if g == "parityD" else section(t, re.search(r"Over approximation paths \([^)]*\): \d+", t).group(0))
    cnt = {"under": int(re.search(r"Under approximation paths: (\d+)", t).group(1)),
           "over": int(re.search(r"Over approximation paths \([^)]*\): (\d+)", t).group(1))}
    r = {"counts": cnt}
    assert len(under) == cnt["under"], (g, "under list vs count")
    if g == "parityD":
        od = section(t, "On-Demand paths: " + re.search(r"On-Demand paths: (\d+)", t).group(1))
        r["onDemand"] = len(od)
        r["under_sub_onDemand"] = under <= od
        par = os.path.join(d, "parity.out")
        if os.path.exists(par):
            pt = open(par).read()
            pover = section(pt, re.search(r"Over approximation paths \([^)]*\): \d+", pt).group(0))
            r["onDemand_sub_parityOver"] = od <= pover
        else:
            r["onDemand_sub_parityOver"] = "parity.out missing"
        ok &= r["under_sub_onDemand"] and r["onDemand_sub_parityOver"] is True   # parityD is checked against parity's R_over
    else:
        assert len(over) == cnt["over"], (g, "over list vs count")
        r["under_sub_over"] = under <= over
        ok &= r["under_sub_over"]
    # D6.4 observation: (alloc, var) pairs vs Andersen on the same graph
    kinds = {}
    for line in open(os.path.join(d, "graph.map.tsv")).read().splitlines()[1:]:
        i, k, _ = line.split("\t", 2); kinds[int(i)] = k
    af = os.path.join(d, "andersen.tsv")
    and_pairs = {(int(o), int(v)) for v, o in (l.split("\t") for l in open(af).read().splitlines() if l)} if os.path.exists(af) and os.path.getsize(af) else None
    def ov(s): return {(a, b) for (a, b) in s if kinds.get(a) == "alloc" and kinds.get(b) == "var"}
    ua = ov(under); r["under_allocVar"] = len(ua)
    if over is not None: oa = ov(over); r["over_allocVar"] = len(oa)
    if and_pairs is not None:
        r["under_allocVar_sub_andersen"] = ua <= and_pairs
        if over is not None: r["over_allocVar_sub_andersen"] = oa <= and_pairs
        r["andersen_pairs"] = len(and_pairs)
    r["time"] = open(os.path.join(d, f"{g}.time")).read().strip().splitlines()[-1]
    res[g] = r
res["ok"] = bool(ok)
json.dump(res, open(os.path.join(d, "check.json"), "w"), indent=1)
print(os.path.basename(d), json.dumps(res))
sys.exit(0 if ok else 1)
PY
done
exit $rc
