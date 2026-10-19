#!/usr/bin/env python3
"""M8 summaries.

    python3 bench/m8_table.py taint      -> bench/results/m8/taint/summary.csv : median/IQR wall and RSS per (grammar, graph),
                                            |R_under|, |R_over| (on-demand for parityD), Diff = over - under, ratio
    python3 bench/m8_table.py precision  -> bench/results/m8/precision.csv : from M7 (bench/results/m7/m7.csv): per program and
                                            encoding R_over - R_under (parity), on-demand vs under, share of variables with
                                            R_under = R_over, avg points-to size of each set vs Spark and Qilin 2c
Median and IQR as in bench/bench_table.py (rep0 = warm-up excluded)."""
import csv, os, re, statistics, sys

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "results")


def q(xs, p):
    xs = sorted(xs); k = (len(xs) - 1) * p; f = int(k); c = min(f + 1, len(xs) - 1)
    return xs[f] + (xs[c] - xs[f]) * (k - f)


def wall(t):
    m = re.search(r"Elapsed \(wall clock\) time \(h:mm:ss or m:ss\): ([\d:.]+)", t)
    parts = [float(x) for x in m.group(1).split(":")] if m else []
    return sum(v * 60 ** i for i, v in enumerate(reversed(parts))) if m else None


def taint():
    raw = os.path.join(root, "m8", "taint", "raw"); rows = []
    for d in sorted(os.listdir(raw)):
        g, b = d.split("-", 1); p = os.path.join(raw, d)
        reps = sorted([f for f in os.listdir(p) if f.endswith(".time")], key=lambda f: int(f[3:-5]))
        ws, rs, outcome = [], [], "ok"
        for f in reps:
            t = open(os.path.join(p, f)).read()
            if "exit=0" not in t:
                outcome = ("OOM" if "OutOfMemoryError" in t else "timeout" if "exit=124" in t else "fail") + "@" + f[:-5]; break
            if f == "rep0.time": continue
            ws.append(wall(t)); rs.append(int(re.search(r"Maximum resident set size \(kbytes\): (\d+)", t).group(1)) / 1024)
        row = {"grammar": g, "graph": b, "outcome": outcome, "reps": len(ws)}
        if ws:
            row.update({"wallS_median": round(statistics.median(ws), 3), "wallS_iqr": round(q(ws, .75) - q(ws, .25), 3),
                        "peakRssMb_median": round(statistics.median(rs), 1)})
        o = os.path.join(p, "rep0.out")
        if os.path.exists(o):
            t = open(o).read()
            u = int(re.search(r"Under approximation paths: (\d+)", t).group(1))
            m = re.search(r"On-Demand paths: (\d+)", t) or re.search(r"Over approximation paths \([^)]*\): (\d+)", t)
            ov = int(m.group(1)); row.update({"under": u, "over": ov, "diff": ov - u, "ratio": round(ov / u, 4) if u else ""})
        rows.append(row)
    return rows, os.path.join(root, "m8", "taint", "summary.csv")


def precision():
    rows = []
    for r in csv.DictReader(open(os.path.join(root, "m7", "m7.csv"))):
        row = {"program": r["program"].replace("qilin.microben.core.", ""), "encoding": r["encoding"]}
        u, o = int(r.get("parity:idrUnderPairs") or 0), int(r.get("parity:idrOverPairs") or 0)
        od = int(r.get("parityD:idrOnDemandPairs") or 0); ud = int(r.get("parityD:idrUnderPairs") or 0)
        row.update({"under": u, "over": o, "diff": o - u, "onDemand": od, "diffOnDemand": od - ud})
        for s, g in [("under", "parity"), ("over", "parity"), ("ondemand", "parityD")]:
            row[f"{s}_avgPts"] = r.get(f"{g}:{s} #Avg Points-to Target without Native Var(CI)", "")
            row[f"{s}_mayFailCasts"] = r.get(f"{g}:{s} #May Fail Cast (Total)", "")
        row["spark_avgPts"] = r.get("parity:spark #Avg Points-to Target without Native Var(CI)", "")
        row["spark_mayFailCasts"] = r.get("parity:spark #May Fail Cast (Total)", "")
        row["vars"] = r.get("parity:under_vsSpark_vars", ""); row["varsEqualSpark"] = r.get("parity:under_vsSpark_varsEqual", "")
        row["varsEqual2c"] = r.get("parity:under_vsCs_varsEqual", "")
        rows.append(row)
    return rows, os.path.join(root, "m8", "precision.csv")


rows, out = {"taint": taint, "precision": precision}[sys.argv[1]]()
os.makedirs(os.path.dirname(out), exist_ok=True)
keys = []
for r in rows:
    for k in r:
        if k not in keys: keys.append(k)
with open(out, "w", newline="") as f:
    w = csv.DictWriter(f, fieldnames=keys); w.writeheader(); w.writerows(rows)
print(out, len(rows), "rows")
