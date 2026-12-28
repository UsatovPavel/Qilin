# CFL-IDR benchmarks

Measure the full analysis time from program launch until it exits. Use benchmark runs that last at least one minute.

## Datasets

| Name | What it is |
| --- | --- |
| Qilin microbenchmarks | Small programs for checking analysis requirements. |
| DaCapo 2006 | A suite of popular Java programs from 2006. |
| NJR-1 (Farmer) | Farmer is a program from NJR-1, a benchmark corpus for static analyzers. |

## Parameters

| Name | What it is |
| --- | --- |
| Vertices | Number of vertices in the graph. |
| Edges | Number of edges in the graph. |
| Input vertices | Object vertices where paths start. |
| End vertices | Variable vertices where paths end. |

Measure the graph at the start of CFL-IDR. A second option is to measure the graph supplied by Qilin's pre-analysis to see what the integration transforms.

## Profiling

- Add markers in the code and measure the time between them.
- Use G1 logs to inspect garbage collection.
- Use JFR or async-profiler to see what happens during a 30-second window.

Profiling is fine during development. For the final coursework benchmarks, measure time with profiling disabled.

## Resources

1. Run on the local machine with 48 GiB for the JVM heap and a 52 GiB hard memory limit.
2. Use a two-hour timeout.
.

# Statistics

## 1. Benchmark runs

All times are in seconds. JVM wall time runs from launch to exit. Qilin phase times are included in the JVM times where indicated. Short runs document coverage and do not qualify for the one-minute performance threshold.

### DaCapo 2006 — UCFS points-to

Vertices and edges describe the constraint graph exported by Qilin before type filtering and reduction. The UCFS-typed JVM includes Soot setup, Spark, graph conversion, solving, verification and import. The last column times Spark alone inside that JVM.

| Program | Vertices | Edges | UCFS-typed JVM wall time | Qilin Spark phase |
| --- | ---: | ---: | ---: | ---: |
| antlr | 70,109 | 129,561 | 48.16 | 19.342 |
| bloat | 77,465 | 156,389 | 54.49 | 19.668 |
| chart | 133,612 | 240,132 | 267.57 | 31.840 |
| eclipse | 208,284 | 428,761 | 778.53 | 73.101 |
| fop | 62,802 | 109,807 | 45.26 | 19.281 |
| hsqldb | 58,318 | 105,111 | 47.67 | 20.938 |
| jython | 105,116 | 328,830 | 217.01 | 37.380 |
| luindex | 58,146 | 104,191 | 41.50 | 19.165 |
| lusearch | 62,450 | 112,266 | 39.09 | 17.910 |
| pmd | 99,315 | 181,543 | 70.89 | 17.266 |
| xalan | 77,811 | 141,226 | 51.61 | 13.352 |

All 11 runs matched Spark on variable–object pairs and call sites. The chart row uses the rerun with an identity-based type cache. It removed all 47 extra pairs from the original run.

### CFL-IDR — Qilin microbenchmarks and Farmer

<details>
<summary>Qilin microbenchmarks — 61 programs and a separate CastFail run with JRE 6</summary>

Spark vertices and edges are counted on the imported constraint graph before conversion for CFL-IDR. Each JVM run included Spark, PAR without type filtering and the Qilin `2c` reference check. The last two columns show graph sizes from a separate typed run.

| Program | Spark vertices | Spark edges | CFL-IDR JVM wall time | Qilin 2c phase | Typed vertices | Typed edges |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| context.cfa.CFA1k0 | 39 | 35 | 1.71 | 0.004 | 322 | 556 |
| context.cfa.CFA1k1 | 41 | 39 | 1.79 | 0.005 | 339 | 782 |
| context.cfa.CFA1k2 | 59 | 58 | 1.97 | 0.005 | 617 | 1,248 |
| context.cfa.CFA2k | 42 | 39 | 1.95 | 0.005 | 367 | 671 |
| context.hyb.Hyb0 | 39 | 35 | 1.63 | 0.004 | 322 | 556 |
| context.hyb.Hyb1 | 53 | 51 | 1.85 | 0.007 | 507 | 953 |
| context.hyb.Hyb2 | 55 | 53 | 1.82 | 0.007 | 457 | 929 |
| context.obj.OBJ1k0 | 57 | 56 | 1.97 | 0.005 | 518 | 1,053 |
| context.obj.OBJ1k1 | 60 | 59 | 1.90 | 0.009 | 543 | 1,082 |
| context.obj.OBJ1k2 | 60 | 59 | 1.80 | 0.007 | 543 | 1,089 |
| context.obj.OBJ1k3 | 43 | 42 | 1.67 | 0.007 | 298 | 625 |
| context.obj.OBJ1k4 | 50 | 49 | 1.86 | 0.005 | 422 | 791 |
| context.obj.OBJ1k5 | 47 | 45 | 1.94 | 0.004 | 368 | 773 |
| context.obj.OBJ2k0 | 56 | 54 | 2.02 | 0.009 | 532 | 1,087 |
| context.obj.OBJ2k1 | 51 | 49 | 1.80 | 0.007 | 409 | 814 |
| context.obj.OBJ2k2 | 59 | 58 | 1.91 | 0.005 | 541 | 1,094 |
| context.type.Type1k0 | 63 | 60 | 1.78 | 0.005 | 552 | 1,109 |
| context.type.Type2k0 | 79 | 78 | 1.80 | 0.008 | 796 | 1,748 |
| core.array.ArrayCopy | 59 | 58 | 2.50 | 0.009 | 518 | 1,201 |
| core.array.ArrayElemTypeFiltering | 45 | 45 | 2.81 | 0.006 | 392 | 738 |
| core.array.ArrayIndex | 33 | 32 | 2.87 | 0.009 | 243 | 489 |
| core.array.MultiArrayComplex | 42 | 42 | 2.79 | 0.008 | 363 | 789 |
| core.array.MultiArraySimple | 38 | 33 | 4.88 | 0.012 | 320 | 567 |
| core.assign.CastSucc | 30 | 24 | 3.02 | 0.005 | 165 | 239 |
| core.assign.InterAssign | 46 | 44 | 2.76 | 0.009 | 305 | 615 |
| core.assign.NullPointer | 28 | 22 | 2.48 | 0.004 | 183 | 273 |
| core.assign.Receiver2This | 50 | 48 | 2.32 | 0.005 | 466 | 1,104 |
| core.assign.Recursion | 35 | 33 | 2.18 | 0.005 | 199 | 403 |
| core.assign.ReturnValue0 | 33 | 30 | 3.69 | 0.010 | 255 | 483 |
| core.assign.ReturnValue1 | 32 | 27 | 2.23 | 0.004 | 230 | 377 |
| core.assign.ReturnValue2 | 38 | 33 | 3.60 | 0.006 | 283 | 489 |
| core.assign.ReturnValue3 | 37 | 33 | 3.10 | 0.009 | 265 | 484 |
| core.assign.SimpleAssign | 28 | 23 | 2.81 | 0.006 | 170 | 282 |
| core.assign.StaticParameter | 32 | 28 | 2.11 | 0.004 | 235 | 447 |
| core.call.StaticCall | 28 | 23 | 3.98 | 0.007 | 170 | 354 |
| core.call.VirtualCall0 | 46 | 41 | 3.11 | 0.005 | 397 | 718 |
| core.call.VirtualCall1 | 38 | 33 | 2.34 | 0.005 | 238 | 447 |
| core.clinit.ClinitNewExpr | 237 | 271 | 2.72 | 0.023 | 2,864 | 20,254 |
| core.clinit.ClinitStaticCall | 55 | 50 | 2.85 | 0.010 | 416 | 932 |
| core.clinit.ClinitStaticLoad | 62 | 57 | 2.76 | 0.007 | 529 | 1,158 |
| core.clinit.ClinitStaticStore | 58 | 53 | 2.12 | 0.008 | 457 | 1,055 |
| core.exception.ExceptionChain | 54 | 62 | 2.34 | 0.008 | 669 | 1,581 |
| core.exception.MethodThrow | 45 | 42 | 2.29 | 0.007 | 341 | 650 |
| core.exception.SimpleException | 56 | 52 | 6.76 | 0.018 | 553 | 1,293 |
| core.field.FieldSensitivity1 | 42 | 41 | 2.98 | 0.006 | 369 | 693 |
| core.field.FieldSensitivity2 | 36 | 33 | 3.83 | 0.009 | 287 | 516 |
| core.field.InstanceLoad | 34 | 30 | 5.04 | 0.006 | 241 | 432 |
| core.field.InstanceStore | 33 | 29 | 3.18 | 0.005 | 223 | 401 |
| core.global.StaticLoad | 31 | 26 | 3.00 | 0.005 | 220 | 382 |
| core.global.StaticStore | 30 | 25 | 3.09 | 0.005 | 205 | 342 |
| core.global.StringConstant | 32 | 26 | 2.60 | 0.005 | 171 | 274 |
| core.natives.ArrayCopy | 57 | 53 | 4.16 | 0.011 | 489 | 1,073 |
| core.natives.ObjectClone | 34 | 29 | 2.96 | 0.006 | 257 | 419 |
| core.natives.PrivilegedActions0 | 42 | 38 | 3.14 | 0.007 | 331 | 677 |
| core.natives.PrivilegedActions2 | 61 | 60 | 4.74 | 0.010 | 601 | 1,278 |
| core.natives.RefArrayGet | 239 | 272 | 3.69 | 0.030 | 3,072 | 21,152 |
| core.natives.RefArraySet | 239 | 272 | 6.75 | 0.033 | 3,072 | 21,152 |
| core.natives.SystemIn | 270 | 303 | 3.30 | 0.041 | 2,790 | 20,679 |
| core.reflog.ArrayNewInstance | 56 | 45 | 2.84 | 0.006 | 338 | 514 |
| core.reflog.ClassForName | 302 | 326 | 3.47 | 0.030 | 3,761 | 23,336 |
| core.reflog.DoopRefBug | 396 | 433 | 2.30 | 0.032 | 4,498 | 27,834 |

A separate CastFail run with JRE 6 deferred `SecurityConstants.<clinit>`. The typed graph had 3,103 vertices and 4,018 ordinary edges. The two JVM runs took 3.58 s and 8.04 s.

</details>

Farmer uses the typed graph at the start of PAR. Qilin `s-2c` ran independently. Its column gives the median of three JVM runs.

| Program | Vertices | Edges | CFL-IDR JVM wall time | Qilin s-2c JVM wall time |
| --- | ---: | ---: | ---: | ---: |
| Farmer (PAR) | 1,842 | 7,403 | 4.61 | 2.43 |

<details>
<summary>Farmer — 11 analyses on the same saved graph</summary>

Each solver JVM reads the saved graph. These times exclude Qilin and export.

| Analysis | JVM wall time |
| --- | ---: |
| MR | 3.47 |
| INT | 2.02 |
| PAR | 2.13 |
| PAR2 | 3.43 |
| PARUnl | 2.49 |
| PARErase | 16.53 |
| PAR2E | 10.24 |
| COM | 26.52 |
| PARD | 216.03 |
| COMD | 381.14 |
| PARk-3 | 12.44 |

</details>

### CFL-IDR after s-2c — filtered Spark graph

Qilin ran `s-2c` and filtered the original Spark graph in one JVM. A second JVM ran PAR on the filtered graph. Edges include logical self-loops. Filtering merged contexts, so these runs measure resource use only.

| Program | Vertices | Edges | PAR JVM wall time | Qilin s-2c phase | s-2c + export JVM wall time | PAR outcome |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Agapi (explicit loops) | 138,753 | 132,413,142 | 3,841.00 | 239.58 | 312.39 | Heap exhausted |
| Agapi (bitmasks) | 138,753 | 132,413,142 | 1,853.84 | 239.58 | 312.39 | Heap exhausted |
| jzlib (explicit loops) | 138,831 | 129,150,950 | 7,200 (limit) | 207.90 | 278.52 | Timeout |

Both Agapi runs read the same export. Agapi had 4,610 object inputs and 651 variable outputs. jzlib had 4,668 inputs and 702 outputs.

## 2. Optimizations

[FLOW.md](../../FLOW.md) describes the changes. Each row compares the same graph with and without the named change. For three-program tests, the example shows one program and the last column gives the change in geometric mean JVM wall time across all three. Negative percentages mean less time. Results from different baselines do not add up.

### Lower JVM wall time

| Optimization | Workload | Example graph | JVM wall time, before → after | Three-program mean change |
| --- | --- | --- | ---: | ---: |
| Reachability only | UCFS-typed | pmd | 1,004.70 → 107.29 | −88.01% |
| Terminal transition index | UCFS-typed | pmd | 117.35 → 90.75 | −15.24% |
| Dead return pruning | UCFS-typed | jython | 345.88 → 217.01 | −20.03% |
| Return check cache | UCFS-typed | jython | 224.25 → 180.66 | −14.05% |
| Final position grouping | UCFS-typed | eclipse | 595.26 → 397.74 | −34.35% |
| Descriptor deduplication | Full GLL, points-to | bloat | 657.49 → 468.43 | −24.75% |
| Loop bitmasks | PAR slice | luindex | 587.84 → 300.01 | −50.50% |
| Dead return pruning after indexing | PAR slice | antlr | 265.16 → 134.05 | −26.99% |
| Terminal transition index + dead return pruning | PAR slice | antlr | 267.92 → 134.05 | −27.98% |
| All four changes from steps 2–5 | PAR slice | antlr | 267.92 → 222.94 | −13.33% |

The points-to tests use DaCapo programs. PAR uses slices of JLex, luindex and antlr with 2,500 queries each. The same change can behave differently in full GLL and reachability-only mode.

### No time savings

| Optimization | Workload | Example graph | JVM wall time, before → after | Three-program mean change |
| --- | --- | --- | ---: | ---: |
| Direct terminal step on return | UCFS-typed | jython | 181.45 → 232.23 | +17.59% |
| Direct terminal step + return edge index | UCFS-typed | jython | 171.58 → 185.26 | +4.81% |
| Descriptor hash mixing | UCFS-typed | jython | 167.75 → 171.65 | +3.02% |
| Open-addressed descriptor table | UCFS-typed | jython | 172.25 → 182.87 | +4.71% |
| Slot hash mixing | UCFS-typed | eclipse | 602.67 → 668.40 | +6.22% |
| Open addressing + slot hash mixing | UCFS-typed | eclipse | 609.61 → 658.02 | +7.56% |
| Group all positions after final positions | UCFS-typed | h2 | 191.47 → 199.88 | +0.18% |
| Return check cache after pruning | PAR slice | antlr | 134.05 → 209.71 | +21.90% |

<details>
<summary>Small gains below the 5% threshold</summary>

| Optimization | Workload | Example graph | JVM wall time, before → after | Three-program mean change |
| --- | --- | --- | ---: | ---: |
| Skip states without terminal transitions | UCFS-typed | bloat | 66.63 → 68.68 | −1.49% |
| Return edge index | UCFS-typed | jython | 169.86 → 167.73 | −0.87% |
| Array queue | Full GLL, points-to | pmd | 882.16 → 871.03 | −1.27% |
| Terminal transition index | PAR slice | antlr | 267.92 → 265.16 | −1.36% |
| Final position grouping after caching | PAR slice | antlr | 209.71 → 222.94 | −1.28% |

</details>

### Farmer — START and END queries

These measurements cover the two grammar queries on the exported Farmer graph. They exclude the CFL-IDR refinement loop. The single-run column uses the median of five JVMs. The last column times one JVM running the query pair 1,200 times.

| Optimization | Graph | Single run, before → after | 1,200 repetitions, before → after |
| --- | --- | ---: | ---: |
| START and END summaries | Farmer | 0.95 → 0.62 | 413.76 → 85.12 |
| Regular graph preprocessing | Farmer | 0.95 → 0.97 | 413.76 → 381.47 |
| Both | Farmer | 0.95 → 0.67 | 413.76 → 77.77 |

## 3. NJR-1 graph statistics after Qilin s-2c

The two series produced 151 distinct exports with JRE 8, `-singleentry` and `-clinit=ONFLY`. These graphs come from the context-sensitive transfers recorded by Qilin. Section 1 reports the separate experiment that filters Spark edges.

JVM wall time covers `s-2c` and export. The s-2c column measures the analysis within that JVM. Inputs count active object contexts and outputs count active application variable contexts. Vertex and edge counts include the extra vertices and logical self-loops needed for PAR. The last two columns split the edges into ordinary edges and logical self-loops.

<details>
<summary>151 NJR-1 programs — JVM wall time and graph sizes</summary>

| Program | JVM wall time (s) | s-2c (s) | Vertices | Edges | Inputs | Outputs | Ordinary edges | Self-loops |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 01-born2snipe-programming-game-ai | 570.49 | 501.61 | 117,302 | 1,270,408,545 | 3,229 | 1,445 | 1,610,841 | 1,268,797,704 |
| 02-champdavis-khovanovhomology | 629.70 | 538.03 | 124,141 | 1,471,456,153 | 3,285 | 4,054 | 1,635,124 | 1,469,821,029 |
| 03-mchllbrt-permcode | 562.28 | 504.60 | 136,478 | 2,226,832,075 | 3,393 | 1,909 | 1,762,750 | 2,225,069,325 |
| 04-themadcreator-delaunay | 512.14 | 462.07 | 164,170 | 3,092,550,520 | 4,342 | 2,646 | 2,158,756 | 3,090,391,764 |
| 05-foxking0416-algorithmtraining | 450.90 | 401.87 | 142,481 | 1,793,414,209 | 4,337 | 3,119 | 2,783,486 | 1,790,630,723 |
| 06-cstriker1407-design-pattern | 468.90 | 400.44 | 133,721 | 1,585,278,646 | 3,886 | 1,386 | 2,673,250 | 1,582,605,396 |
| 07-sixtam-args | 499.34 | 433.54 | 128,379 | 1,576,111,724 | 3,517 | 3,479 | 1,725,050 | 1,574,386,674 |
| 08-hoten-java-delaunay | 844.50 | 771.09 | 232,697 | 5,825,207,528 | 5,469 | 16,273 | 2,831,572 | 5,822,375,956 |
| 09-jannlab-jannlab | 443.29 | 378.16 | 149,699 | 2,230,670,196 | 3,310 | 14,434 | 1,685,649 | 2,228,984,547 |
| 10-anasbenis-miniprojetmay | 433.06 | 378.87 | 5,013 | 453,637 | 132 | 1,995 | 7,172 | 446,465 |
| 11-ymnk-jzlib | 427.86 | 373.24 | 3,172 | 155,997 | 175 | 861 | 4,286 | 151,711 |
| 12-dusan-rychnovsky-chess-endgames | 454.23 | 399.28 | 169,560 | 4,445,654,163 | 3,475 | 13,994 | 1,947,982 | 4,443,706,181 |
| 13-kineolyan-jspec | 427.93 | 375.39 | 10,345 | 3,430,755 | 1,327 | 3,092 | 25,700 | 3,405,055 |
| 14-wnr-othello | 687.06 | 620.93 | 218,032 | 7,613,215,257 | 4,618 | 1,457 | 2,801,041 | 7,610,414,216 |
| 15-azmisov-racko-ai | 408.54 | 361.28 | 119,567 | 1,308,625,468 | 3,354 | 1,508 | 1,727,038 | 1,306,898,430 |
| 16-a2800276-event-java | 397.40 | 350.64 | 117,634 | 1,250,702,474 | 3,263 | 779 | 1,639,608 | 1,249,062,866 |
| 17-gilleain-signatures | 418.65 | 357.30 | 156,884 | 3,450,938,867 | 3,369 | 10,645 | 1,889,795 | 3,449,049,072 |
| 18-laforge49-jactor2 | 892.19 | 833.25 | 187,561 | 3,486,773,927 | 4,872 | 1,333 | 2,759,571 | 3,484,014,356 |
| 19-beckchr-juel | 443.50 | 382.39 | 129,234 | 1,473,488,307 | 3,439 | 585 | 1,718,579 | 1,471,769,728 |
| 20-ptalanov-softwaredesigncourse2013 | 404.14 | 347.86 | 139,395 | 2,351,900,994 | 3,289 | 3,208 | 1,759,864 | 2,350,141,130 |
| 21-schlabberdog-blocks | 398.67 | 350.36 | 151,415 | 2,833,060,994 | 3,442 | 7,146 | 1,806,210 | 2,831,254,784 |
| 22-shidasan-konohacoffee | 415.78 | 361.15 | 127,728 | 1,587,050,699 | 3,372 | 5,367 | 1,657,071 | 1,585,393,628 |
| 23-bdkosher-card-games | 419.15 | 360.30 | 157,230 | 3,207,528,979 | 3,486 | 9,270 | 1,861,822 | 3,205,667,157 |
| 24-docx-personal-timetabling | 423.23 | 364.06 | 155,223 | 3,276,403,311 | 3,444 | 10,042 | 1,844,681 | 3,274,558,630 |
| 25-ctriposs-bigcache | 421.16 | 371.12 | 120,967 | 1,341,846,071 | 3,358 | 1,869 | 1,654,622 | 1,340,191,449 |
| 26-ratchette-rummikub | 410.71 | 362.17 | 177,694 | 4,467,396,123 | 3,629 | 18,070 | 2,053,411 | 4,465,342,712 |
| 27-petermikitsh-pizzadeliverysystem | 516.74 | 462.67 | 169,855 | 3,414,879,827 | 3,900 | 2,149 | 2,034,901 | 3,412,844,926 |
| 29-steveliles-health | 447.44 | 385.46 | 126,766 | 1,499,650,195 | 3,404 | 3,150 | 1,673,685 | 1,497,976,510 |
| 30-alokhan-linkstatenetworksimulation | 400.27 | 353.67 | 152,536 | 2,995,194,361 | 3,384 | 8,182 | 1,802,845 | 2,993,391,516 |
| 31-tatianaslod-daootp | 381.72 | 335.02 | 125,466 | 1,546,057,480 | 3,267 | 1,425 | 1,720,227 | 1,544,337,253 |
| 032-octomarat-drunkard | 379.10 | 334.27 | 136,544 | 2,217,870,665 | 3,354 | 2,033 | 1,757,273 | 2,216,113,392 |
| 034-gao715108023-resourcemonitor | 459.09 | 402.19 | 130,132 | 1,488,508,180 | 3,639 | 1,579 | 1,820,542 | 1,486,687,638 |
| 035-abmargb-oursim-ext | 417.54 | 362.78 | 144,425 | 2,624,149,396 | 3,446 | 1,342 | 1,861,062 | 2,622,288,334 |
| 036-dburggie-jatrace | 454.81 | 401.32 | 3,690 | 425,541 | 187 | 1,305 | 6,735 | 418,806 |
| 037-saulguillermo-agapi | 408.37 | 348.39 | 2,539 | 89,636 | 110 | 771 | 4,909 | 84,727 |
| 038-js-labs-js-collider | 391.47 | 333.68 | 121,026 | 1,312,200,087 | 3,410 | 1,026 | 1,683,897 | 1,310,516,190 |
| 039-normchan-craps-simulator | 386.60 | 327.08 | 116,362 | 1,225,355,902 | 3,275 | 657 | 1,678,436 | 1,223,677,466 |
| 040-pusuo-patchca | 486.02 | 440.16 | 144,151 | 1,739,065,505 | 4,364 | 630 | 1,954,508 | 1,737,110,997 |
| 041-antonpoznyak-logfilegenerator | 403.17 | 345.37 | 124,872 | 1,465,588,505 | 3,348 | 3,647 | 1,685,256 | 1,463,903,249 |
| 042-ralfbiedert-jcores | 400.77 | 354.96 | 124,785 | 1,418,997,191 | 3,597 | 1,478 | 1,693,484 | 1,417,303,707 |
| 043-wsuetholz-discountstrategy | 376.11 | 325.99 | 3,516 | 293,058 | 103 | 1,331 | 4,152 | 288,906 |
| 044-farom57-astroiddriver | 415.15 | 368.20 | 121,870 | 1,375,638,379 | 3,303 | 2,459 | 1,673,460 | 1,373,964,919 |
| 045-wjch111-ptsp2013wang | 385.58 | 340.31 | 120,843 | 1,338,238,337 | 3,317 | 2,245 | 1,630,790 | 1,336,607,547 |
| 046-emiliano-fiuba-2013-2c-7510 | 402.92 | 341.69 | 118,306 | 1,291,265,685 | 3,236 | 1,650 | 1,616,961 | 1,289,648,724 |
| 047-salihan04-moblima | 435.81 | 390.24 | 156,760 | 3,132,069,407 | 3,726 | 3,334 | 1,942,355 | 3,130,127,052 |
| 048-florianpilz-concurrent-hash-collision | 388.89 | 334.94 | 124,825 | 1,497,764,981 | 3,330 | 4,355 | 1,691,339 | 1,496,073,642 |
| 049-unsegnor-hipotetizador | 389.45 | 337.75 | 151,637 | 3,153,391,256 | 3,309 | 8,970 | 1,861,202 | 3,151,530,054 |
| 050-kamanov-drunkard | 406.70 | 352.95 | 116,375 | 1,243,423,074 | 3,234 | 1,021 | 1,607,557 | 1,241,815,517 |
| 051-jlink-parse4sjm | 391.52 | 332.04 | 145,505 | 2,711,737,771 | 3,412 | 5,787 | 1,785,041 | 2,709,952,730 |
| 052-malictus-klang | 402.98 | 346.83 | 129,010 | 1,458,940,236 | 3,594 | 2,362 | 1,705,696 | 1,457,234,540 |
| 053-benos-9k-initial3d-stage1 | 390.21 | 343.91 | 135,785 | 2,177,724,386 | 3,379 | 1,352 | 1,749,842 | 2,175,974,544 |
| 054-lindenb-dataindexer | 424.73 | 376.85 | 157,947 | 3,432,012,467 | 3,393 | 9,401 | 2,005,901 | 3,430,006,566 |
| 055-gmiyer-myastro | 378.81 | 332.96 | 123,211 | 1,378,679,666 | 3,372 | 1,891 | 1,660,946 | 1,377,018,720 |
| 056-rembau-complie | 396.89 | 328.36 | 135,830 | 1,630,527,266 | 3,954 | 2,012 | 2,687,380 | 1,627,839,886 |
| 057-guwere-p2psearch | 430.49 | 375.56 | 154,934 | 3,026,082,550 | 3,699 | 2,063 | 1,991,223 | 3,024,091,327 |
| 059-peteratt-hdfs-replication-simulator | 390.42 | 326.16 | 123,049 | 1,416,881,970 | 3,348 | 3,075 | 1,673,060 | 1,415,208,910 |
| 060-ghuillaume-csa | 380.97 | 320.88 | 123,092 | 1,453,559,448 | 3,260 | 3,991 | 1,643,004 | 1,451,916,444 |
| 061-isma3l-tp2 | 404.40 | 351.70 | 122,186 | 1,380,021,587 | 3,365 | 2,290 | 1,663,895 | 1,378,357,692 |
| 062-thefakemontyontherun-open688 | 380.10 | 332.41 | 131,469 | 1,723,649,124 | 3,300 | 6,534 | 1,695,803 | 1,721,953,321 |
| 063-zeldon-bigdata-class | 394.06 | 336.90 | 161,831 | 3,080,649,630 | 4,257 | 3,678 | 2,942,280 | 3,077,707,350 |
| 064-yehonal-unisa-prog2-jdm | 482.16 | 417.18 | 167,428 | 4,242,881,330 | 3,800 | 8,097 | 2,074,981 | 4,240,806,349 |
| 065-fabioalmeid-tp01ftc | 375.63 | 330.01 | 139,295 | 2,482,834,871 | 3,383 | 2,418 | 1,767,651 | 2,481,067,220 |
| 066-noxx90-jflam | 398.47 | 351.96 | 127,442 | 1,501,284,310 | 3,443 | 3,085 | 1,693,700 | 1,499,590,610 |
| 067-jules2689-csi4124 | 391.63 | 331.98 | 117,676 | 1,264,265,343 | 3,316 | 1,042 | 1,617,528 | 1,262,647,815 |
| 068-wenbocao-microsoft-drone | 382.77 | 326.83 | 4,050 | 399,584 | 145 | 1,514 | 5,478 | 394,106 |
| 069-jmhorjus-efcp-implementation | 400.06 | 344.44 | 126,497 | 1,452,677,390 | 3,461 | 3,108 | 1,679,138 | 1,450,998,252 |
| 070-johnpease-557-hw3 | 404.35 | 359.41 | 133,599 | 1,641,149,503 | 3,571 | 4,101 | 1,719,153 | 1,639,430,350 |
| 071-hugobraga-college | 397.89 | 341.53 | 138,840 | 2,281,854,143 | 3,530 | 1,925 | 1,779,434 | 2,280,074,709 |
| 072-jfimbett-qbnb | 400.01 | 346.08 | 120,230 | 1,342,468,893 | 3,352 | 2,083 | 1,631,532 | 1,340,837,361 |
| 074-tef-pipeline | 388.92 | 328.75 | 135,099 | 1,909,403,323 | 3,354 | 9,549 | 1,704,535 | 1,907,698,788 |
| 075-mp1401-misterx | 382.97 | 330.62 | 140,854 | 2,442,061,087 | 3,320 | 4,120 | 1,753,343 | 2,440,307,744 |
| 076-vikaleshch-task1 | 460.18 | 387.74 | 156,414 | 3,186,103,846 | 3,454 | 4,201 | 1,977,952 | 3,184,125,894 |
| 077-kianyangchn-drivenow | 392.28 | 346.57 | 135,592 | 1,793,762,719 | 3,469 | 7,895 | 1,680,494 | 1,792,082,225 |
| 078-alexanderandreev-parking | 425.99 | 379.05 | 135,635 | 1,685,100,137 | 3,433 | 3,252 | 1,750,168 | 1,683,349,969 |
| 079-hatlessfox-stpatricksimulation | 382.49 | 336.40 | 135,326 | 2,175,048,164 | 3,341 | 1,457 | 1,753,415 | 2,173,294,749 |
| 080-isostorm-rpgame | 376.11 | 331.08 | 120,070 | 1,353,578,791 | 3,302 | 2,527 | 1,631,658 | 1,351,947,133 |
| 081-stevenreyn-regionviewer | 401.80 | 355.87 | 182,605 | 5,057,681,380 | 3,595 | 17,195 | 2,080,730 | 5,055,600,650 |
| 082-alexgalushka-e97-assignment3 | 379.54 | 334.25 | 125,207 | 1,459,091,843 | 3,475 | 3,368 | 1,719,983 | 1,457,371,860 |
| 083-craigonic-jasl | 431.98 | 384.67 | 141,156 | 1,838,873,626 | 3,682 | 5,614 | 1,778,854 | 1,837,094,772 |
| 084-ansbalin-rbn | 483.01 | 436.30 | 138,340 | 1,783,415,815 | 4,004 | 4,532 | 1,807,405 | 1,781,608,410 |
| 085-mark-lacdao-rpgclient | 435.07 | 373.31 | 129,987 | 1,498,240,546 | 3,417 | 894 | 1,732,904 | 1,496,507,642 |
| 086-tonyj321-root-play | 435.15 | 377.29 | 130,726 | 1,595,322,093 | 3,636 | 3,601 | 1,708,130 | 1,593,613,963 |
| 087-yurgenbeerman-javaoop-with-maven | 378.14 | 315.62 | 156,490 | 3,416,345,085 | 3,292 | 11,101 | 1,809,330 | 3,414,535,755 |
| 088-robocafaz-rummyj | 730.24 | 661.87 | 199,335 | 4,428,739,043 | 4,812 | 4,377 | 2,558,465 | 4,426,180,578 |
| 089-dpjayasekara-crypthouse | 444.33 | 377.48 | 143,000 | 2,033,159,311 | 3,593 | 9,359 | 2,246,081 | 2,030,913,230 |
| 090-jakaldama-pipeline-simulator | 413.32 | 354.72 | 2,191 | 51,443 | 108 | 355 | 2,994 | 48,449 |
| 091-ggrandes-bouncer | 437.90 | 388.11 | 156,615 | 2,174,629,489 | 4,141 | 6,999 | 2,981,063 | 2,171,648,426 |
| 092-nadilsons-reflection-dsl | 416.10 | 363.90 | 125,774 | 1,524,216,831 | 3,376 | 4,540 | 1,724,199 | 1,522,492,632 |
| 093-martinmarinov-honproj | 458.85 | 396.51 | 224,167 | 8,005,716,716 | 3,559 | 43,141 | 2,170,424 | 8,003,546,292 |
| 094-schanq-live-algorithm | 430.03 | 376.81 | 125,911 | 1,506,539,032 | 3,795 | 2,248 | 1,759,704 | 1,504,779,328 |
| 095-wheezepuppet-collegediversity | 474.14 | 416.31 | 132,064 | 1,580,332,989 | 3,607 | 2,806 | 1,742,787 | 1,578,590,202 |
| 096-kokakiwi-mclauncher | 407.40 | 347.85 | 120,723 | 1,384,855,460 | 3,352 | 2,834 | 1,635,622 | 1,383,219,838 |
| 097-jacenlakiir-tivoo | 406.08 | 357.62 | 121,302 | 1,347,018,057 | 3,419 | 1,670 | 1,662,474 | 1,345,355,583 |
| 099-ikaroskappler-ikrs-http | 484.39 | 434.74 | 140,774 | 1,995,299,486 | 3,496 | 9,687 | 1,767,715 | 1,993,531,771 |
| 100-elfrasco-design-principles | 410.58 | 356.71 | 131,038 | 1,510,299,106 | 3,454 | 740 | 1,745,884 | 1,508,553,222 |
| 101-intersectaustralia-rifcs | 370.28 | 312.58 | 121,569 | 1,380,739,797 | 3,324 | 2,786 | 1,638,194 | 1,379,101,603 |
| 103-dwendelen-cg2-1 | 373.92 | 324.62 | 121,467 | 1,395,830,797 | 3,549 | 2,504 | 1,621,216 | 1,394,209,581 |
| 104-trimax-venta | 461.15 | 413.56 | 178,247 | 3,805,696,494 | 4,442 | 3,726 | 3,135,740 | 3,802,560,754 |
| 105-ondrasej-gplan | 405.04 | 355.39 | 217,548 | 7,195,585,588 | 3,452 | 40,457 | 1,974,668 | 7,193,610,920 |
| 106-mikaello-inf3110-oblig1 | 352.00 | 306.47 | 149,698 | 3,011,916,985 | 3,467 | 7,570 | 1,781,569 | 3,010,135,416 |
| 107-raichuman9-swimmer526 | 408.12 | 362.84 | 155,899 | 2,123,633,748 | 4,457 | 6,396 | 3,137,754 | 2,120,495,994 |
| 108-sarobe-difficultyinvestigation | 356.65 | 306.26 | 116,498 | 889,733,412 | 3,259 | 6,139 | 1,652,976 | 888,080,436 |
| 109-novokrest-drunkardgame | 377.53 | 315.23 | 118,894 | 1,324,796,133 | 3,241 | 2,340 | 1,611,528 | 1,323,184,605 |
| 110-twentylemon-sudoku-generator | 388.30 | 341.78 | 147,065 | 2,697,021,733 | 3,514 | 5,627 | 1,877,940 | 2,695,143,793 |
| 111-dhana-krishnasamy-inmemoryjms | 458.48 | 398.32 | 136,431 | 1,608,501,179 | 3,556 | 1,449 | 1,765,697 | 1,606,735,482 |
| 112-maxime-collin-mediatheque | 401.87 | 339.15 | 183,279 | 3,186,558,060 | 3,418 | 27,764 | 1,810,124 | 3,184,747,936 |
| 113-kosmask-recordplayer | 375.15 | 320.88 | 7,468 | 1,146,443 | 153 | 2,929 | 10,201 | 1,136,242 |
| 114-rolandotr-db-comparison | 408.63 | 351.53 | 164,358 | 3,614,473,166 | 3,687 | 13,137 | 1,876,258 | 3,612,596,908 |
| 115-cyberpython-jawesomechart | 467.87 | 421.37 | 148,129 | 1,896,393,310 | 4,422 | 2,545 | 1,959,821 | 1,894,433,489 |
| 116-adsonrocha-pd321 | 403.37 | 337.54 | 145,104 | 2,106,613,534 | 3,662 | 11,284 | 1,773,293 | 2,104,840,241 |
| 117-cooijmanstim-hobo | 404.27 | 349.67 | 173,855 | 4,289,904,664 | 3,576 | 16,108 | 1,980,700 | 4,287,923,964 |
| 118-nbartlett-sequence-memoizer | 392.22 | 340.64 | 147,457 | 2,853,872,341 | 3,350 | 6,751 | 1,823,132 | 2,852,049,209 |
| 119-gurbano-petulant-octo-sudoku | 382.36 | 335.83 | 148,427 | 2,665,618,616 | 3,491 | 5,835 | 1,889,320 | 2,663,729,296 |
| 120-tedwon-scribe-log4j-appender | 465.48 | 400.28 | 132,791 | 1,557,274,006 | 3,531 | 759 | 1,777,789 | 1,555,496,217 |
| 121-tobiasscharnowski-chess | 398.29 | 341.15 | 128,798 | 1,623,700,813 | 3,359 | 5,719 | 1,659,153 | 1,622,041,660 |
| 122-eobermuhlner-jhuge | 460.73 | 395.89 | 139,979 | 1,845,982,393 | 3,704 | 6,048 | 1,770,321 | 1,844,212,072 |
| 123-taczge-rdf-store | 416.08 | 372.88 | 186,898 | 5,637,481,840 | 3,532 | 25,346 | 2,081,492 | 5,635,400,348 |
| 124-kobantser-calculator | 421.30 | 373.80 | 134,465 | 1,607,385,359 | 3,652 | 1,484 | 1,762,007 | 1,605,623,352 |
| 125-kevinjdolan-darwin | 722.95 | 670.04 | 217,839 | 5,122,109,252 | 5,265 | 10,150 | 2,639,200 | 5,119,470,052 |
| 126-timmitby-epam | 422.84 | 372.50 | 154,224 | 2,988,600,288 | 3,462 | 2,568 | 1,993,344 | 2,986,606,944 |
| 127-quickhull3d-quickhull3d | 404.55 | 345.18 | 132,882 | 1,567,154,124 | 3,447 | 1,723 | 1,748,560 | 1,565,405,564 |
| 128-goldolphin-mi | 396.91 | 342.90 | 149,450 | 2,918,237,079 | 3,908 | 9,005 | 2,808,383 | 2,915,428,696 |
| 129-ctriposs-bigmap | 453.74 | 394.96 | 139,543 | 1,768,416,742 | 3,556 | 3,921 | 1,789,011 | 1,766,627,731 |
| 130-jmacglashan-commandstotasks | 432.46 | 373.19 | 179,952 | 5,060,831,758 | 3,545 | 19,570 | 2,110,234 | 5,058,721,524 |
| 131-ahmedelmorsy-cafetria-simulation | 357.79 | 312.07 | 135,739 | 1,706,461,346 | 3,439 | 6,423 | 1,704,379 | 1,704,756,967 |
| 132-datomic-fressian | 419.59 | 359.49 | 151,120 | 2,424,623,055 | 3,701 | 14,290 | 1,755,605 | 2,422,867,450 |
| 133-klapaukh-jtuttepoly | 395.82 | 335.70 | 195,019 | 6,179,830,200 | 3,736 | 26,317 | 2,212,842 | 6,177,617,358 |
| 135-serkan-ozal-ocean-of-memories | 650.53 | 587.17 | 160,365 | 2,170,722,907 | 4,113 | 740 | 2,246,762 | 2,168,476,145 |
| 136-sweider-banksystem-javalab8 | 436.51 | 388.60 | 132,166 | 1,538,209,778 | 3,512 | 920 | 1,762,151 | 1,536,447,627 |
| 137-forax-lambda-perf | 458.80 | 411.89 | 157,696 | 2,266,909,948 | 4,147 | 5,307 | 2,101,654 | 2,264,808,294 |
| 138-coolhand2-dnd-attributegui | 696.25 | 643.20 | 201,804 | 4,520,540,874 | 5,069 | 1,214 | 2,656,496 | 4,517,884,378 |
| 139-karlney-tetris-ai | 426.47 | 379.56 | 132,784 | 1,590,015,857 | 3,540 | 1,748 | 1,748,873 | 1,588,266,984 |
| 140-atorvdm-patterns | 383.78 | 337.47 | 120,095 | 1,337,228,883 | 3,390 | 2,085 | 1,631,070 | 1,335,597,813 |
| 141-au-research-ands-rifcs-api | 359.40 | 314.81 | 124,155 | 1,459,862,269 | 3,363 | 3,818 | 1,645,212 | 1,458,217,057 |
| 142-samkio-dungeonator | 394.75 | 349.64 | 122,963 | 1,433,867,707 | 3,336 | 3,333 | 1,628,617 | 1,432,239,090 |
| 143-hugofeng-hospitalproject | 359.80 | 313.48 | 12,796 | 5,815,299 | 235 | 5,169 | 25,147 | 5,790,152 |
| 144-smcpeak-ded | 410.68 | 352.46 | 234,707 | 7,982,304,873 | 3,792 | 38,484 | 2,326,181 | 7,979,978,692 |
| 145-sergeykrivohatskiy-tiny-database | 395.75 | 349.34 | 162,433 | 3,420,214,229 | 3,496 | 12,713 | 1,842,909 | 3,418,371,320 |
| 146-jasonxjiang-pokemonevolutionaryalgorithm | 436.30 | 391.93 | 125,918 | 1,488,436,148 | 4,232 | 2,469 | 1,665,786 | 1,486,770,362 |
| 147-przemekgalazka-legacycode | 442.81 | 385.85 | 138,121 | 1,740,027,701 | 3,676 | 3,359 | 1,947,559 | 1,738,080,142 |
| 148-arsaell-edt | 369.78 | 323.13 | 182,834 | 4,160,853,121 | 3,612 | 20,303 | 2,039,609 | 4,158,813,512 |
| 149-ppilger-oop-2 | 443.10 | 387.94 | 159,753 | 2,490,562,511 | 4,010 | 13,894 | 1,903,579 | 2,488,658,932 |
| 150-fikr4n-itl-java | 381.49 | 321.61 | 120,078 | 1,353,476,559 | 3,640 | 2,166 | 1,621,363 | 1,351,855,196 |
| 151-byang223-turnbapi | 449.78 | 390.84 | 164,433 | 2,639,139,667 | 4,027 | 13,773 | 1,874,742 | 2,637,264,925 |
| 152-spirosikmd-inmdsy-08 | 504.79 | 440.44 | 167,819 | 3,460,792,344 | 3,845 | 1,290 | 2,054,474 | 3,458,737,870 |
| 153-poragchowdhury-securitygame | 380.70 | 334.72 | 146,730 | 2,590,914,862 | 3,536 | 4,709 | 1,852,237 | 2,589,062,625 |
| 154-kyorohiro-hetimautil | 396.89 | 344.47 | 132,146 | 1,689,587,244 | 3,462 | 5,872 | 1,707,217 | 1,687,880,027 |
| 155-diegopliebana-gebt | 395.93 | 345.97 | 130,528 | 1,617,030,738 | 3,462 | 2,584 | 1,750,574 | 1,615,280,164 |
| 156-nalbachk-miditophaseshift | 522.81 | 460.61 | 190,375 | 4,627,468,438 | 4,782 | 12,385 | 3,569,506 | 4,623,898,932 |
| 157-abliss-poker | 433.97 | 386.43 | 175,470 | 4,609,084,659 | 3,310 | 14,365 | 2,207,014 | 4,606,877,645 |
| 158-toby1984-3dtest | 653.66 | 586.24 | 200,130 | 4,465,086,229 | 4,947 | 7,867 | 2,509,881 | 4,462,576,348 |

</details>
