#!/usr/bin/env python3
"""Markdown tables for the M5 note from bench/results/m5/summary.csv (python3 bench/bench_table.py m5 first).

    python3 bench/m5_report.py
Per program: Spark solve (sparkMs) and, for every UCFS configuration, the analysis total on top of Spark's call graph
(ucfsTotalMs = export + typed export + UCFS input graph + solve + inject), its ratio to sparkMs of the same program (medians),
wall time and peak RSS of the JVM; failed series show their outcome and the repetition where they failed."""
import csv, os

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "results", "m5")
rows = list(csv.DictReader(open(os.path.join(root, "summary.csv"))))
by = {(r["program"], r["config"]): r for r in rows}
progs = []
for r in rows:
    if r["program"] not in progs: progs.append(r["program"])
C = ["typed", "typed-reduce", "typed-ro", "typed-reduce-ro", "typed-subset", "plain"]


def f(x, d=1):
    return f"{float(x):.{d}f}" if x not in (None, "") else "—"


print("| программа | Spark: решение, с (IQR) | конфигурация UCFS | исход | UCFS всего, с (IQR) | из них решение, с | UCFS / Spark | wall JVM, с (IQR) | пиковый RSS, ГиБ |")
print("|---|---|---|---|---|---|---|---|---|")
for p in progs:
    sp = by.get((p, "spark"))
    s_med = float(sp["sparkMs_median"]) / 1000 if sp and sp.get("sparkMs_median") else None
    s_cell = f"{s_med:.2f} ({float(sp['sparkMs_iqr']) / 1000:.2f})" if s_med else "—"
    first = True
    for c in C:
        r = by.get((p, c))
        if not r: continue
        name = p.replace("qilin.microben.core.", "") if first else ""
        sc = s_cell if first else ""
        first = False
        if r["outcome"] != "ok" or not r.get("ucfsTotalMs_median"):
            print(f"| {name} | {sc} | {c} | {r['outcome']} | — | — | — | — | — |"); continue
        tot = float(r["ucfsTotalMs_median"]) / 1000
        print(f"| {name} | {sc} | {c} | ok ({r['reps']}) | {tot:.2f} ({float(r['ucfsTotalMs_iqr']) / 1000:.2f}) | "
              f"{float(r['ucfsSolveMs_median']) / 1000:.2f} | {tot / s_med:.1f}× | {f(r['wallS_median'])} ({f(r['wallS_iqr'])}) | "
              f"{float(r['peakRssMb_median']) / 1024:.1f} |")
