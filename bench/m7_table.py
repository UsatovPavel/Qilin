#!/usr/bin/env python3
"""M7 summary and checks over bench/results/m7/raw (written by bench/m7_compare.sh).

    python3 bench/m7_table.py            -> bench/results/m7/m7.csv, prints checks; exit 1 if a check fails

Checks per program and encoding (D7.3): R_under ⊆ R_over (parity run, pair level), R_under ⊆ on-demand (parityD run,
pair level), on-demand ⊆ R_over (variable level, the two runs export the same graph), and for heap+pb
R_under(alloc,var) ⊆ Andersen. A failed run (OOM/timeout) is reported as an outcome, not as a failed check."""
import csv, json, os, re, sys

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "results", "m7")
raw = os.path.join(root, "raw")
rows, bad = [], []


def pts(d):
    f = os.path.join(d, "pts.tsv")
    if not os.path.exists(f): return None
    return {tuple(map(int, l.split("\t"))) for l in open(f).read().splitlines() if l}


for prog in sorted(os.listdir(raw)):
    encs = sorted({x.rsplit("-", 1)[0] for x in os.listdir(os.path.join(raw, prog))})
    for enc in encs:
        r = {"program": prog, "encoding": enc}
        st = {}
        for g in ["parity", "parityD"]:
            d = os.path.join(raw, prog, f"{enc}-{g}")
            t = open(os.path.join(d, "time.txt")).read() if os.path.exists(os.path.join(d, "time.txt")) else ""
            m = re.search(r"exit=(\d+)", t); ex = int(m.group(1)) if m else None
            m = re.search(r"Maximum resident set size \(kbytes\): (\d+)", t)
            r[f"{g}_peakRssMb"] = int(m.group(1)) // 1024 if m else ""
            sf = os.path.join(d, "stats.json")
            if os.path.exists(sf):
                s = json.load(open(sf)); s.pop("qilinArgs", None); st[g] = s
                r[f"{g}_outcome"] = "ok"
                for k, v in s.items():
                    if k.startswith("idr #"): continue  # computed after the --cs-oracle scene reset in the 9dab883 runs: invalid
                    if k.startswith(("idr", "under", "over", "ondemand", "andersen", "reachable", "vars", "allocs", "spark #", "cs")) or k.endswith("Ms"):
                        r[f"{g}:{k}"] = v
            else:
                tail = t + (open(os.path.join(d, "log.tail")).read() if os.path.exists(os.path.join(d, "log.tail")) else "")
                r[f"{g}_outcome"] = "OOM" if "OutOfMemoryError" in tail else "timeout" if ex == 124 else f"fail({ex})"
        checks = []
        if "parity" in st: checks.append(("under⊆over", st["parity"].get("idrUnderSubOver") == "true"))
        if "parityD" in st: checks.append(("under⊆ondemand", st["parityD"].get("idrUnderSubOnDemand") == "true"))
        if "parity" in st and "parityD" in st:
            a, b = pts(os.path.join(raw, prog, f"{enc}-parityD")), pts(os.path.join(raw, prog, f"{enc}-parity"))
            checks.append(("ondemand⊆over", a is not None and b is not None and a <= b))
        if enc in ("heappb", "heapcipb") and "parity" in st:
            checks.append((f"{enc} under⊆Andersen", st["parity"].get("idrUnderSubAndersen") == "true"))
        r["checks"] = ";".join(f"{n}={'ok' if ok else 'FAIL'}" for n, ok in checks)
        bad += [(prog, enc, n) for n, ok in checks if not ok]
        rows.append(r)

keys = []
for r in rows:
    for k in r:
        if k not in keys: keys.append(k)
os.makedirs(root, exist_ok=True)
with open(os.path.join(root, "m7.csv"), "w", newline="") as f:
    w = csv.DictWriter(f, fieldnames=keys); w.writeheader(); w.writerows(rows)
print(f"rows={len(rows)} failed_checks={len(bad)}")
for b in bad: print("FAIL", *b)
sys.exit(1 if bad else 0)
