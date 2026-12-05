# CFL-IDR benchmarks

Measure the wall-clock time from launch of the analysis process until it exits.
This includes JVM startup, Qilin pre-analysis, graph export and preparation,
CFL-IDR, and writing the result. Use performance cases that run for at least
one minute. Use short cases to check correctness.

For input preparation and argument vectors, see the [benchmark workflow](benchmarks/README.md).

## Datasets

| Name | What it is |
| --- | --- |
| Qilin microbenchmarks | Small Java programs with assertions that check specific analysis behaviour, such as aliasing, casts, and call contexts. |
| DaCapo 2006 | A suite of Java applications used to measure analysis on application bytecode and its libraries. |
| NJR-1 (Farmer) | NJR-1 is a corpus of Java programs prepared for static analysis. Farmer is one program from the corpus. |

## Graph metrics

Measure the graph passed to CFL-IDR after export and any graph preparation.
If recording the graph from Qilin's pre-analysis as well, identify the two
graphs by stage and describe the transformations between them. See the
[graph conversion rules](INTEGRATIONS.md).

| Name | What it is |
| --- | --- |
| Vertices | Number of vertices in the graph passed to the solver. |
| Edges | Number of labelled edges in that graph. When masks represent several logical edges, record both stored edges and the number of logical edges represented. |
| Input vertices | Object allocation vertices from which the points-to paths start. |
| Output vertices | Variable vertices where the points-to paths end. |

For reverse traversal, record the actual direction and keep the object and
variable counts tied to their roles in the result. Record the query scope
and count, the number of points-to pairs, and whether the results completed.

## Profiling

- Record timestamps at phase boundaries. At minimum, record Qilin pre-analysis,
  export, solver input preparation, CFL-IDR phases, and output.
- Use G1 and retain its GC log to inspect heap occupancy and pause times.
- Use JFR and async-profiler for 30-second diagnostic windows. Record which
  phase each window covers and which profiler settings were enabled.

Profiled runs are useful during development. For the final timing comparison,
repeat each configuration with JFR and async-profiler disabled, using the
same input, JRE model, and resource limits.

## Resources

| Setting | Limit |
| --- | --- |
| Java heap | 48 GiB (`-Xmx48g`). |
| Process group memory | 52 GiB hard limit (`MemoryMax=52G`). |
| Timeout | 2 hours per program and analysis configuration, including pre-analysis, export, and result writing. |

Run one benchmark at a time on the local machine. Save the command, selected
analysis, application and library inputs, JRE model, runtime JDK, wall time,
peak memory, and exit status. Keep timeout and out-of-memory results with the
last completed phase and any partial output.
