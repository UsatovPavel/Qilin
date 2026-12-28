# Introduction

Static analysis is a way to learn about a program before running it.

One task in static analysis is to find out which objects a variable can point to. This is called the [points-to relation](https://manu.sridharan.net/files/oopsla05.pdf).

[Qilin](https://doi.org/10.4230/LIPIcs.ECOOP.2022.30) is a toolkit for solving this problem in Java. How does it work? [Soot](https://github.com/soot-oss/soot) converts the code into a labeled directed graph. We can run an optional preliminary analysis (such as `s-`), then choose and run the main analysis.

[UCFS](https://github.com/FormalLanguageConstrainedPathQuerying/UCFS) takes a graph, a set of start vertices, a set of end vertices and a grammar. Which end vertices can we reach from the start vertices? The grammar tells us which labels we can use along a path and in what order.

[CFL-IDR](https://github.com/RodionovMaxim05/cfl-idr-with-gll) implements algorithms from [this paper](https://doi.org/10.1007/s10009-025-00787-0) that can solve the points-to problem quickly and with good precision. The analysis is context-sensitive. It takes into account where a method is called from or where an object is accessed from.

The main goal of this research is to integrate UCFS and CFL-IDR into Qilin and benchmark them against Qilin’s native analyses.

This integration lets us use different grammars for analysis in Qilin. A grammar is a higher-level abstraction than an algorithm or code.

# Current progress

**Our contributions so far**

- [Qilin](https://github.com/UsatovPavel/Qilin) — the UCFS module, including the integration and a [graph transformation](../src/main/kotlin/qilin/ucfs/graph/TypedGraph.kt) that takes types into account to improve precision.
- [CFL-IDR](https://github.com/UsatovPavel/cfl-idr-with-gll) — support for graph preprocessing.
- [UCFS](https://github.com/UsatovPavel/UCFS) — [optimizations](#optimizations).
- [UCFS PR #53](https://github.com/FormalLanguageConstrainedPathQuerying/UCFS/pull/53) — one of these optimizations adds a mode that skips building the SPPF, a large data structure in UCFS.

## The UCFS module in Qilin

We created this module to integrate UCFS and CFL-IDR into Qilin. This report does not cover everything. Please read [README.md](../README.md) and [INTEGRATIONS.md](INTEGRATIONS.md) for details.

See the [evaluation requirements](../../FLOW.md#development-flow) and [benchmark results](BENCHMARK.md#statistics).

### Context-insensitive analysis

We implemented basic [points-to analysis](https://manu.sridharan.net/files/oopsla05.pdf). It gives the same variable–object pairs as Qilin’s Spark analysis but runs [2–5 times slower](BENCHMARK.md#dacapo-2006--ucfs-points-to).

### Context-sensitive analysis

We found that `s-2c` was the fastest Qilin analysis on the DaCapo benchmarks.

[`s-`](https://doi.org/10.1007/978-3-030-88806-0_13) is the preliminary analysis. `2c` is the main analysis.

We used PAR, the fastest analysis in [the paper’s experiments](https://doi.org/10.1007/s10009-025-00787-0), as our baseline.

On the [microbenchmarks and Farmer](BENCHMARK.md#cfl-idr--qilin-microbenchmarks-and-farmer), PAR gave the same results as `s-2c`. The other analyses from the paper returned the same number of pairs.

On most programs, however, we ran out of memory or hit the time limit.

# Problem

See the example in [issue #9](https://github.com/UsatovPavel/Qilin/issues/9).

CFL-IDR looks for paths with balanced labeled brackets. Sometimes a variable can point to an object even though the brackets along the path between them in the Soot graph are unbalanced.

This happens in three cases.

1. The variable is static. It can be accessed from different places, so it does not matter which functions we enter or leave.
2. The path starts inside a function.
3. The path ends inside a function.

Consider the third case.

```java
{
    var x = new A();
    func(x);
}

void func(Object x) {
    var b = x;
}
```

To conclude that `b` can point to the same object as `x`, we have to ignore the fact that the path from `x` to `b` contains an opening bracket for the call to `func` but no closing bracket.

We currently solve this problem by [adding self-loops](INTEGRATIONS.md#graph-conversion-rules-qilin--cfl-idr) to start vertices, end vertices and vertices representing static fields.

These loops account for 99.7% of the edges in large graphs from the DaCapo benchmarks. They are the bottleneck.

# Optimizations

So far, we have made UCFS about 2.5 times faster with [seven optimizations](../../FLOW.md#development-flow).

We also tried [optimizations that did not work](BENCHMARK.md#no-time-savings).

The time we saved is small compared with the overhead of the loops.

# Experiments

## Running CFL-IDR after s-2c

**Hypothesis**

We already have `s-2c`, which works on these programs. Could we use its results to rule out paths in the original graph? We could exclude paths to objects that `s-2c` says a variable cannot point to.

**Result**

We reduced the number of vertices by about 50% and the number of loops by about 80%, but we [still ran out of memory](BENCHMARK.md#cfl-idr-after-s-2c--filtered-spark-graph).

[Related PR with changes to CFL-IDR](https://github.com/UsatovPavel/cfl-idr-with-gll/pull/1)

## Kotlin applications

This is a topic for future work. We should stop here for now, as it falls outside our current goal.

**Hypothesis**

Kotlin is compatible with Java, so we should be able to analyze Kotlin programs.

We had to modify Qilin to do this.

**Result**

Context-insensitive analysis worked. We analyzed [Clikt](https://github.com/ajalt/clikt/tree/5.1.0) and [Markdown](https://github.com/JetBrains/markdown/tree/0.7.18.1) and got the same pairs as Spark. Our analysis ran 15–30 times slower.

`s-2c` timed out on these programs.

[Kotlin experiment branch](https://github.com/UsatovPavel/Qilin/tree/experiments/kotlin/bench/kotlin)

# Conclusion

Both integrations are ready.

We are still optimizing context-sensitive analysis. The problem is that some paths in the graph contain unmatched function calls.
