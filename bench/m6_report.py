#!/usr/bin/env python3
"""Markdown tables for M6 from bench/results/m6 (taint/summary.tsv, qilin/<prog>/{check.json,stats.json,*.time}).

    python3 bench/m6_report.py
"""
import csv, json, os, re

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "results", "m6")
t = os.path.join(root, "taint", "summary.tsv")
if os.path.exists(t):
    rows = list(csv.DictReader(open(t), delimiter="\t"))
    ok = sum(r["status"] == "OK" for r in rows)
    print(f"### D6.1: cfl-idr на графах taint против сохранённых результатов\n\nСовпало {ok} из {len(rows)} (граф × грамматика).\n")
    print("| грамматика | граф | R_under | R_over / on-demand | сохранено | статус | время, RSS |\n|---|---|---|---|---|---|---|")
    for r in rows:
        print(f"| {r['grammar']} | {r['graph']} | {r['under']} | {r['over']} | {r['saved_under']} / {r['saved_over']} | {r['status']} | {r['time']} |")
    print()
def status(d, c):
    """'ok' only if at least one grammar ran and every check held; a failed run shows its error"""
    ran = [g for g in ["parity", "se", "parityD"] if isinstance(c.get(g), dict)]
    if ran: return "ok" if c.get("ok") else "НАРУШЕНО"
    for g in ["parity", "se", "parityD"]:
        f = os.path.join(d, f"{g}.time")
        if os.path.exists(f):
            t = open(f).read()
            if "OutOfMemoryError" in t:
                m = re.search(r"Approximation.kt:\d+\)", t); ph = "over-approx" if "getMROverApprox" in t else ""
                return f"{g}: OOM {ph} ({t.strip().splitlines()[-1]})"
            if "Exception" in t or "Error" in t: return f"{g}: ошибка"
    return "—"


q = os.path.join(root, "qilin")
if os.path.isdir(q):
    print("### D6.3: графы, выгруженные из Qilin (кодирование vf)\n")
    print("| программа | V | E | меток α (op+cp) | меток β (ob+cb) | parity under/over | se under/over | parityD on-demand | включения | (alloc,var) under / Андерсен | время parity |")
    print("|---|---|---|---|---|---|---|---|---|---|---|")
    for p in sorted(os.listdir(q)):
        d = os.path.join(q, p)
        st = json.load(open(os.path.join(d, "stats.json"))) if os.path.exists(os.path.join(d, "stats.json")) else {}
        ph = open(os.path.join(d, "phases.txt")).read() if os.path.exists(os.path.join(d, "phases.txt")) else ""
        def g(k):
            m = re.search(rf"{k}=(\d+)", ph); return st.get(k, m.group(1) if m else "")
        c = json.load(open(os.path.join(d, "check.json"))) if os.path.exists(os.path.join(d, "check.json")) else {}
        def cnt(x): return f"{c[x]['counts']['under']}/{c[x]['counts']['over']}" if isinstance(c.get(x), dict) else str(c.get(x, "—"))
        od = c["parityD"].get("onDemand") if isinstance(c.get("parityD"), dict) else c.get("parityD", "—")
        par = c.get("parity") if isinstance(c.get("parity"), dict) else {}
        tm = par.get("time", "")
        if not tm and os.path.exists(os.path.join(d, "parity.time")):
            tm = open(os.path.join(d, "parity.time")).read().strip().splitlines()[-1][:80] if open(os.path.join(d, "parity.time")).read().strip() else ""
        print(f"| {p.replace('qilin.microben.core.', '')} | {g('vertices')} | {g('idrEdges')} | {g('idrAlphaKinds')} | {g('idrBetaKinds')} | "
              f"{cnt('parity')} | {cnt('se')} | {od} | {status(d, c)} | "
              f"{par.get('under_allocVar', '')} / {par.get('andersen_pairs', '')} | {tm} |")
