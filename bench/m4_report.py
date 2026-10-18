#!/usr/bin/env python3
"""Markdown tables for the M4 note from bench/results/m4/m4_<mode>.csv (run bench/m4_table.py first).

    python3 bench/m4_report.py > bench/results/m4/m4_tables.md
"""
import csv, os

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "results", "m4")
M = ["#Reachable Method (CI)", "#Call Edge(CI)", "#Virtual Call Site(Polymorphic)", "#May Fail Cast (Total)",
     "#Avg Points-to Target without Native Var(CI)"]


def load(mode):
    p = os.path.join(root, f"m4_{mode}.csv")
    return list(csv.DictReader(open(p))) if os.path.exists(p) else []


def short(p):
    return p.replace("qilin.microben.core.", "")


def i(r, k):
    try:
        return int(r.get(k) or 0)
    except ValueError:
        return 0


typed = load("typed")
if typed:
    ok = [r for r in typed if r["outcome"] == "ok"]
    exact = [r for r in ok if r["oracle_varsEqual"] == r["oracle_vars"] and r["cg_missing"] == "0" and r["cg_extra"] == "0"]
    metr = [r for r in ok if all(r.get("spark " + m) == r.get("typed " + m) for m in M)]
    print(f"## UCFS-typed vs Spark (mode `typed`)\n")
    print(f"Programs: {len(typed)}, finished: {len(ok)}, exact per-variable and derived-call-graph match: {len(exact)}, "
          f"all five Qilin metrics equal: {len(metr)}; variables compared: {sum(i(r,'oracle_vars') for r in ok)}, "
          f"pairs: {sum(i(r,'oracle_sparkPairs') for r in ok)}.\n")
    bad = [r for r in typed if r not in exact]
    if bad:
        print("Not exact / not finished:\n")
        print("| program | outcome | vars ≠ | missing | extra | cg missing | cg extra |\n|---|---|---|---|---|---|---|")
        for r in bad:
            print(f"| {short(r['program'])} | {r['outcome']} | {i(r,'oracle_vars')-i(r,'oracle_varsEqual')} | "
                  f"{r.get('oracle_missingPairs','')} | {r.get('oracle_extraPairs','')} | {r.get('cg_missing','')} | {r.get('cg_extra','')} |")
        print()
    print("Largest programs (by reachable methods):\n")
    print("| program | methods | vertices | edges | tags | gates | pairs | Spark, s | UCFS solve, s | peak RSS, MB | outcome |")
    print("|---|---|---|---|---|---|---|---|---|---|---|")
    for r in sorted(typed, key=lambda r: -i(r, "reachableMethods"))[:10]:
        print(f"| {short(r['program'])} | {r.get('reachableMethods','')} | {r.get('vertices','')} | {r.get('edges','')} | "
              f"{r.get('tags','')} | {r.get('gates','')} | {r.get('oracle_sparkPairs','')} | "
              f"{i(r,'sparkMs')/1000:.1f} | {i(r,'ucfsSolveMs')/1000:.1f} | {r.get('peakRssMb','')} | {r['outcome']} |")
    print()
    print("Qilin metrics (Spark = UCFS-typed after import), largest programs:\n")
    print("| program | " + " | ".join(m.strip('#') for m in M) + " |\n|---|" + "---|" * len(M))
    for r in sorted(ok, key=lambda r: -i(r, "reachableMethods"))[:10]:
        cells = []
        for m in M:
            s, t = r.get("spark " + m, ""), r.get("typed " + m, "")
            if m.startswith("#Avg"):
                s, t = f"{float(s):.3f}" if s else s, f"{float(t):.3f}" if t else t
            cells.append(s if s == t else f"{s} / {t}")
        print(f"| {short(r['program'])} | " + " | ".join(cells) + " |")
    print()

for mode in ["typed-reduce"]:
    rs = load(mode)
    if rs:
        print(f"## Mode `{mode}`\n")
        print("| program | outcome | vars = | vars | reducedStarts | edges → reduced | UCFS solve, s | peak RSS, MB |\n|---|---|---|---|---|---|---|---|")
        for r in sorted(rs, key=lambda r: -i(r, "reachableMethods")):
            print(f"| {short(r['program'])} | {r['outcome']} | {r.get('oracle_varsEqual','')} | {r.get('oracle_vars','')} | "
                  f"{r.get('reducedStarts','')} | {r.get('typedEdges','')} → {r.get('reducedEdges','')} | "
                  f"{i(r,'ucfsSolveMs')/1000:.1f} | {r.get('peakRssMb','')} |")
        print()

cl = load("classify")
if cl:
    F = ["ALLOC", "ASSIGN", "LOAD", "DISPATCH", "EMPTY_ARRAY"]
    print("## UCFS-plain and filter ablations (mode `classify`)\n")
    print("Andersen = typed graph with every Spark filter off (grammar v2); plain = M3 grammar (checked equal to Andersen where it finished).\n")
    print("| program | outcome | Spark pairs | Andersen extra pairs | Spark ⊄ Andersen vars | plain = Andersen | "
          + " | ".join(f"no{f} extra/missing" for f in F) + " |")
    print("|---|---|---|---|---|---|" + "---|" * len(F))
    for r in sorted(cl, key=lambda r: -i(r, "reachableMethods")):
        sub = i(r, "andersen_varsSubset") + i(r, "andersen_varsIncomparable")
        print(f"| {short(r['program'])} | {r['outcome']} | {r.get('andersen_sparkPairs','')} | {r.get('andersen_extraPairs','')} | "
              f"{sub} | {r.get('allOffEqualsPlain','')} | "
              + " | ".join(f"{r.get('no'+f+'_extraPairs','')}/{r.get('no'+f+'_missingPairs','')}" for f in F) + " |")
    print()
    classes = {}
    for r in cl:
        for k, v in r.items():
            if k.startswith("class_") and v:
                classes.setdefault(k[6:], 0)
                classes[k[6:]] += int(v)
    if classes:
        print("Classes of Andersen's extra pairs (filter whose single removal produces the pair), summed over programs:\n")
        print("| class | pairs |\n|---|---|")
        for k, v in sorted(classes.items(), key=lambda kv: -kv[1]):
            print(f"| {k} | {v} |")
        print()
