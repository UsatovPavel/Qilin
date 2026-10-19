#!/usr/bin/env python3
"""Aggregates bench/results/m4/raw/<prog>/<mode>/ into one CSV per mode: bench/results/m4/m4_<mode>.csv.
Columns: program, exit status, wall time, peak RSS (from /usr/bin/time -v), then every key of stats.json."""
import csv, json, os, re, sys

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "results", "m4")
raw = os.path.join(root, "raw")
rows = {}
for prog in sorted(os.listdir(raw)):
    for mode in sorted(os.listdir(os.path.join(raw, prog))):
        d = os.path.join(raw, prog, mode)
        r = {"program": prog}
        t = open(os.path.join(d, "time.txt")).read() if os.path.exists(os.path.join(d, "time.txt")) else ""
        m = re.search(r"exit=(\d+)", t); r["exit"] = int(m.group(1)) if m else ""
        m = re.search(r"Maximum resident set size \(kbytes\): (\d+)", t); r["peakRssMb"] = int(m.group(1)) // 1024 if m else ""
        m = re.search(r"Elapsed \(wall clock\) time \(h:mm:ss or m:ss\): ([\d:.]+)", t)
        if m:
            parts = [float(x) for x in m.group(1).split(":")]
            r["wallS"] = round(sum(v * 60 ** i for i, v in enumerate(reversed(parts))), 2)
        tail = open(os.path.join(d, "log.tail")).read() if os.path.exists(os.path.join(d, "log.tail")) else ""
        r["outcome"] = ("ok" if os.path.exists(os.path.join(d, "stats.json")) else
                        "OOM" if "OutOfMemoryError" in tail + t else "timeout" if r["exit"] == 124 else f"fail({r['exit']})")
        if os.path.exists(os.path.join(d, "stats.json")):
            s = json.load(open(os.path.join(d, "stats.json")))
            s.pop("qilinArgs", None)
            r.update(s)
            if s.get("plainM3") == "pending":
                r["outcome"] = "partial: plain " + ("OOM" if "OutOfMemoryError" in tail + t else "timeout" if r["exit"] == 124 else f"fail({r['exit']})")
        rows.setdefault(mode, []).append(r)
for mode, rs in rows.items():
    keys = []
    for r in rs:
        for k in r:
            if k not in keys: keys.append(k)
    out = os.path.join(root, f"m4_{mode}.csv")
    with open(out, "w", newline="") as f:
        w = csv.DictWriter(f, fieldnames=keys); w.writeheader(); w.writerows(rs)
    print(out, len(rs), "rows")
