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
