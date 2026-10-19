#!/usr/bin/env python3
"""Markdown tables for the M8 note from bench/results/m8/{taint/summary.csv, summary.csv, precision.csv}.

    python3 bench/m8_table.py taint && python3 bench/bench_table.py m8 && python3 bench/m8_table.py precision
    python3 bench/m8_report.py
"""
import collections, csv, os, re, statistics

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "results")
W = "/home/usatovpavel/edu/Diploma_work_Local/repository/cfl-idr-with-gll/benchmark/results/taint/benchmark_results_kotlin.txt"

# 1. taint
rows = list(csv.DictReader(open(os.path.join(root, "m8", "taint", "summary.csv"))))
saved = {}
for line in open(W):
    c = [x.strip() for x in line.split("|")]
    if len(c) >= 7 and c[1].endswith(".dot"):
        saved[(c[0], c[1][:-4])] = (c[2], c[3], int(c[4]), int(c[5]))
G = ["parity", "parity2", "se", "parityD"]
print("### Время cfl-idr на графах taint (медиана wall, с ± IQR; 5 повторов после прогрева; в скобках — сохранённое среднее репозитория)\n")
print("| граф | " + " | ".join(G) + " | Diff (parity / parityD) |\n|---|" + "---|" * (len(G) + 1))
by = {(r["grammar"], r["graph"]): r for r in rows}
for b in sorted({r["graph"] for r in rows}):
    cells = []
    for g in G:
        r = by.get((g, b)); s = saved.get((g, b))
        cells.append(f"{r['wallS_median']} ± {r['wallS_iqr']} ({s[0].split('±')[0] if s else '—'})" if r and r["outcome"] == "ok" else (r["outcome"] if r else "—"))
    dp = by.get(("parity", b)); dd = by.get(("parityD", b))
    cells.append(f"{dp['diff'] if dp else ''} / {dd['diff'] if dd else ''}")
    print(f"| {b} | " + " | ".join(cells) + " |")
tot = {g: (sum(float(r["wallS_median"]) for r in rows if r["grammar"] == g), sum(float(saved[(g, r['graph'])][0].split('±')[0]) for r in rows if r["grammar"] == g)) for g in G}
print("\nСуммы по 11 графам (наша медиана / сохранённое среднее): " + "; ".join(f"{g}: {a:.1f} / {b:.1f} с" for g, (a, b) in tot.items()))
mism = sum((int(r["under"]), int(r["over"])) != (saved[(r['grammar'], r['graph'])][2], saved[(r['grammar'], r['graph'])][3]) for r in rows)
print(f"\nЧисла |R_under|, |R_over| (on-demand для parityD) совпадают с сохранёнными: {len(rows) - mism} из {len(rows)}.\n")

# 2. Qilin graphs
rows = list(csv.DictReader(open(os.path.join(root, "m8", "summary.csv"))))
print("### Время на графах Qilin (медиана ± IQR, 5 повторов): wall JVM, с / решатель, мс (Spark: `sparkMs`; UCFS: `ucfsTotalMs`; cfl-idr: `idrTotalMs` = выгрузка + подпроцесс cfl-idr (`idrSolveMs`, вкл. старт JVM) + импорт)\n")
C = ["spark", "typed"] + [f"idr-{e}-{g}" for g in ["parity", "parityD"] for e in ["vf", "vfpb", "heappb", "heapcipb"]]
print("| программа | " + " | ".join(C) + " |\n|---|" + "---|" * len(C))
by = {(r["program"], r["config"]): r for r in rows}
for p in sorted({r["program"] for r in rows}):
    cells = []
    for c in C:
        r = by.get((p, c))
        if not r or r["outcome"] != "ok": cells.append(r["outcome"] if r else "—"); continue
        solver = r.get("sparkMs_median") if c == "spark" else (r.get("ucfsTotalMs_median") if c == "typed" else r.get("idrTotalMs_median"))
        siqr = r.get("sparkMs_iqr") if c == "spark" else (r.get("ucfsTotalMs_iqr") if c == "typed" else r.get("idrTotalMs_iqr"))
        cells.append(f"{r['wallS_median']} ± {r['wallS_iqr']} / {float(solver):.0f} ± {float(siqr or 0):.0f}")
    print(f"| {p.replace('qilin.microben.core.', '')} | " + " | ".join(cells) + " |")
print()

# 3. precision
rs = list(csv.DictReader(open(os.path.join(root, "m8", "precision.csv"))))
print("### Точность (из M7 v3, 43 малые программы P1)\n")
print("| кодирование | Σ(R_over − R_under), parity | Σ(on-demand − R_under) | программ с R_under = R_over | переменных = Spark | медиана / минимум (ср. points-to IDR / Spark) |\n|---|---|---|---|---|---|")
by = collections.defaultdict(list)
for r in rs: by[r["encoding"]].append(r)
for e, name in [("vf", "vf"), ("vfpb", "vf+pb"), ("heappb", "heap+pb"), ("heapcipb", "heap-CI+pb")]:
    l = by[e]
    rat = [float(r["under_avgPts"]) / float(r["spark_avgPts"]) for r in l if r["under_avgPts"] and r["spark_avgPts"] and float(r["spark_avgPts"]) > 0]
    print(f"| {name} | {sum(int(r['diff']) for r in l)} | {sum(int(r['diffOnDemand']) for r in l)} | {sum(int(r['diff']) == 0 for r in l)} / {len(l)} | "
          f"{sum(int(r['varsEqualSpark'] or 0) for r in l)} / {sum(int(r['vars'] or 0) for r in l)} | {statistics.median(rat):.3f} / {min(rat):.3f} |")

# 4. precision per program (D8.2): for every program and encoding — R_over − R_under (parity), on-demand − R_under (parityD),
#    variables = Spark and = Qilin 2c (of all variables), avg points-to of R_under / Spark, #May Fail Cast of R_under / Spark
print("\n### Точность по программам (R_under грамматики parity; «=Sp»/«=2c» — переменных, у которых множество совпало со Spark / с Qilin 2c, из всех; переменная с неотображённым в 2c узлом считается несовпавшей с 2c, D29; «on-d.−u.» — |on-demand| − |R_under| грамматики parityD)\n")
E = [("vf", "vf"), ("vfpb", "vf+pb"), ("heappb", "heap+pb"), ("heapcipb", "heap-CI+pb")]
print("| программа | перем. | Spark ср. pts / mayFail | " + " | ".join(f"{n}: Diff, on-d.−u., =Sp, =2c, ср. pts, mayFail" for _, n in E) + " |")
print("|---|---|---|" + "---|" * len(E))
byp = collections.defaultdict(dict)
for r in rs: byp[r["program"]][r["encoding"]] = r
for p in sorted(byp):
    d = byp[p]; any_ = next(iter(d.values()))
    sp = f"{float(any_['spark_avgPts']):.3f} / {any_['spark_mayFailCasts']}" if any_["spark_avgPts"] else "—"
    cells = []
    for e, _ in E:
        r = d.get(e)
        if not r: cells.append("—"); continue
        ap = f"{float(r['under_avgPts']):.3f}" if r["under_avgPts"] else "—"
        cells.append(f"{r['diff']}, {r['diffOnDemand']}, {r['varsEqualSpark']}, {r['varsEqual2c']}, {ap}, {r['under_mayFailCasts']}")
    print(f"| {p} | {any_['vars']} | {sp} | " + " | ".join(cells) + " |")
