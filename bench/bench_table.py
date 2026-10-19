#!/usr/bin/env python3
"""Summary of bench/bench.sh results: median and IQR over the measured reps (rep1..repN; rep0 = warm-up).

    python3 bench/bench_table.py <suite>    -> bench/results/<suite>/summary.csv (+ printed table)

Per (program, config): outcome (ok / OOM / timeout / fail), number of measured reps, median and IQR (Q3 - Q1, linear
interpolation as numpy's default) of wall time and peak RSS (/usr/bin/time -v) and of each phase in stats.json
(milliseconds). `ucfsTotalMs` = export + typedExport + ucfsGraph + ucfsSolve + inject (whichever exist): the time an
analysis on top of Spark's call graph costs; `idrTotalMs` = idrExport + idrSolve + inject."""
import csv, json, os, re, statistics, sys

suite = sys.argv[1]
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "results", suite)
raw = os.path.join(root, "raw")


def q(xs, p):
    xs = sorted(xs)
    if not xs: return None
    k = (len(xs) - 1) * p
    f = int(k); c = min(f + 1, len(xs) - 1)
    return xs[f] + (xs[c] - xs[f]) * (k - f)


def wall(t):
    m = re.search(r"Elapsed \(wall clock\) time \(h:mm:ss or m:ss\): ([\d:.]+)", t)
    if not m: return None
    parts = [float(x) for x in m.group(1).split(":")]
    return sum(v * 60 ** i for i, v in enumerate(reversed(parts)))


def fail_phase(cfg, d, text):
    """the phase that did not finish: the one after the last PHASE line printed by the CLI (+ a hint from the stack)"""
    seq = ["sootSetup", "spark", "export"] + (["idrExport", "idrSolve"] if cfg.startswith("idr") else
           (["ucfsGraph", "ucfsSolve"] if cfg == "plain" else ["typedExport", "ucfsGraph", "ucfsSolve"])) + ["inject"]
    done = []
    f = os.path.join(d, "phases.txt")
    if os.path.exists(f):
        done = [m.group(1) for m in re.finditer(r"^PHASE (\w+)Ms=", open(f).read(), re.M)]
    nxt = next((p for p in seq if p not in done), "after inject")
    # typed configurations time the UCFS input graph and the solve inside one call (no PHASE lines of their own):
    # the stack trace tells which one failed
    if nxt in ("ucfsGraph", "ucfsSolve") and "org.ucfs.parser" in text:
        return "ucfsSolve (Gll.parse)"
    return nxt


PH = ["sootSetupMs", "sparkMs", "exportMs", "typedExportMs", "ucfsGraphMs", "ucfsSolveMs", "idrExportMs", "idrSolveMs", "injectMs"]
rows = []
for prog in sorted(os.listdir(raw)):
    for cfg in sorted(os.listdir(os.path.join(raw, prog))):
        reps = sorted(os.listdir(os.path.join(raw, prog, cfg)), key=lambda r: int(r[3:]))
        meas, outcome = [], "ok"
        for r in reps:
            d = os.path.join(raw, prog, cfg, r)
            t = open(os.path.join(d, "time.txt")).read() if os.path.exists(os.path.join(d, "time.txt")) else ""
            m = re.search(r"exit=(\d+)", t); ex = int(m.group(1)) if m else None
            if ex != 0:
                tail = t + (open(os.path.join(d, "log.tail")).read() if os.path.exists(os.path.join(d, "log.tail")) else "")
                outcome = ("OOM" if "OutOfMemoryError" in tail else "timeout" if ex == 124 else f"fail({ex})") + f"@{r}"
                outcome += " in " + fail_phase(cfg, d, tail)
                break
            if r == "rep0": continue
            s = json.load(open(os.path.join(d, "stats.json")))
            m = re.search(r"Maximum resident set size \(kbytes\): (\d+)", t)
            s["wallS"] = wall(t); s["peakRssMb"] = int(m.group(1)) / 1024 if m else None
            if "ucfsSolveMs" in s:
                s["ucfsTotalMs"] = sum(s.get(k, 0) for k in ["exportMs", "typedExportMs", "ucfsGraphMs", "ucfsSolveMs", "injectMs"])
            if "idrSolveMs" in s:
                s["idrTotalMs"] = sum(s.get(k, 0) for k in ["exportMs", "idrExportMs", "idrSolveMs", "injectMs"])
            meas.append(s)
        row = {"program": prog, "config": cfg, "outcome": outcome, "reps": len(meas)}
        for k in ["wallS", "peakRssMb"] + PH + ["ucfsTotalMs", "idrTotalMs"]:
            xs = [s[k] for s in meas if s.get(k) is not None]
            if xs and any(x for x in xs):
                row[f"{k}_median"] = round(statistics.median(xs), 3)
                row[f"{k}_iqr"] = round(q(xs, 0.75) - q(xs, 0.25), 3)
        if meas:
            for k in ["vertices", "edges", "reachableMethods", "pairs", "idrVertices", "idrEdges", "idrAlphaKinds", "idrBetaKinds", "reducedStarts", "reducedEdges"]:
                if k in meas[0]: row[k] = meas[0][k]
        rows.append(row)
keys = []
for r in rows:
    for k in r:
        if k not in keys: keys.append(k)
with open(os.path.join(root, "summary.csv"), "w", newline="") as f:
    w = csv.DictWriter(f, fieldnames=keys); w.writeheader(); w.writerows(rows)
for r in rows:
    print(r["program"].replace("qilin.microben.core.", ""), r["config"], r["outcome"], r["reps"],
          "wall", r.get("wallS_median"), "±", r.get("wallS_iqr"), "rss", r.get("peakRssMb_median"),
          "spark", r.get("sparkMs_median"), "ucfs", r.get("ucfsTotalMs_median"), "idr", r.get("idrTotalMs_median"))
