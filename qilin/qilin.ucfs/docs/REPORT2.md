# Progress report 2

## Harness

We brought Qilin, CFL-IDR and UCFS into [one repository](https://github.com/UsatovPavel/Qilin/pull/17) so we can develop them together and check the contracts between them in CI. Each pull request still changes only one of the three projects.

## Incremental GLL

On the [experimental branch](https://github.com/UsatovPavel/Qilin/tree/36bd9a052cb1804e184083331befc406277f06ae), we made GLL incremental in two ways.

- [Between passes](https://github.com/UsatovPavel/Qilin/pull/29), when CFL-IDR removes edges, GLL can reuse results that do not depend on those edges.
- [Within a pass](https://github.com/UsatovPavel/Qilin/pull/33), GLL propagates only new results. Suppose a GLL call has already reached vertices `{A, B}` in a particular grammar state. When `{B, C, D}` arrive, we only propagate `{C, D}`.

We tried several other optimizations. That work is still in progress.

## The benchmark problem

In our [first benchmarks](BENCHMARK.md#cfl-idr--qilin-microbenchmarks-and-farmer), CFL-IDR finished Farmer in 4.61 seconds. On [larger NJR programs](BENCHMARK.md#cfl-idr-after-s-2c--filtered-spark-graph), we ran out of memory or hit the time limit. Most vertices in those graphs came from the Java runtime libraries.

We limited how far we followed calls from application code into the libraries. At depth five, CFL-IDR finished Agapi. This gave us a way to [test changes on the same input and then increase the depth](drafts/state-of-coursework.md#code-state). A result at depth five only tells us about that smaller graph.

## What does the graph need to express?

I started asking this question after looking at the [first report](REPORT_PROGRESS.md#problem). We had a general-purpose solver, so I expected to be able to try a new analysis just by changing the grammar.

Consider an object created inside a method and returned to its caller. The path from the object to the caller’s variable contains a return. The corresponding call happened before the object existed. A grammar that requires every return to match a call on this path would miss the object.

We used to add loops to make such paths balance. On large graphs the loops accounted for [almost all the edges](REPORT_PROGRESS.md#problem). A [partially balanced grammar](https://github.com/UsatovPavel/Qilin/pull/22) lets us remove the loops at the start and end of the path.

Static fields pose a different problem. One method can write a value and another can read it through an unrelated chain of calls. [Qilin treats the field as a global variable](https://drops.dagstuhl.de/storage/00lipics/lipics-vol222-ecoop2022/LIPIcs.ECOOP.2022.30/LIPIcs.ECOOP.2022.30.pdf#page=16). In our experimental version, we [reset the call context at the read](https://github.com/UsatovPavel/Qilin/pull/43). We still need to understand how to do this efficiently.

[Qilin discovers calls](https://drops.dagstuhl.de/storage/00lipics/lipics-vol222-ecoop2022/LIPIcs.ECOOP.2022.30/LIPIcs.ECOOP.2022.30.pdf#page=6) while it propagates points-to information. Our integration has to decide which operations to encode as edges and which constraints to express in the grammar. That choice is part of the analysis.

## What would count as an improvement?

So far, we have no clear advantage over Qilin’s `s-2c` in speed or precision. What the integration gives us is a way to try different grammars on a Java program.

I want to keep Spark unchanged. It gives us a common starting point for comparing graph conversions in Qilin, refinement algorithms in CFL-IDR and changes to GLL in UCFS. I would start with the graph. How does each conversion affect running time and precision?

We have already tried using `s-2c` to [filter the graph exported from Spark](BENCHMARK.md#cfl-idr-after-s-2c--filtered-spark-graph) before running CFL-IDR. Can we rule out a variable–object pair that `s-2c` kept and explain why the variable can never point to that object? That would be a concrete gain in precision.

Qilin can choose which methods need more context. Could we make a similar choice in our analysis? Where CFL-IDR gives different lower and upper bounds, the pairs between them are a natural place to look.

Another question is whether we can add a method to GLL’s input when we discover a call to it. Reusing work after deleting edges is a first step. Adding edges can also make previously unreachable calls possible.

## Next week

I want to finish this stage of development. Our [workflow](../../FLOW.md) tells us how to measure time and memory. It still leaves me to decide which properties of a Java program the graph must preserve.

I have spent too much time approving changes suggested by AI. As the code grew, the description of the algorithm fell behind. I want to write down the conversion rules myself, explain why each one is needed and then use AI to test those decisions.

I will start with Farmer, move to small NJR programs and then try DaCapo. For the final measurements, I need a machine with a known memory budget. My laptop has 64 GiB of RAM.

I want to understand the difference between our timings and those in [Table 5 of the Qilin paper](https://drops.dagstuhl.de/storage/00lipics/lipics-vol222-ecoop2022/LIPIcs.ECOOP.2022.30/LIPIcs.ECOOP.2022.30.pdf#page=21). On `luindex`, Qilin took 25 seconds with `2obj` and 23 seconds with `S-2obj`. Both use object sensitivity. Our usual baseline, `s-2c`, uses call sites. The authors used JDK 6 and a machine with 512 GB of RAM. My notes put a local run at about five minutes. I need to check which analysis we ran, which libraries we included and when we started and stopped the timer before I can explain the difference.

I also want to look at SootUp and study two ideas in the literature. Can [relation chaining](https://doi.org/10.1145/3798270) reduce repeated work on Java field accesses? Could [data-dependent grammars](https://www.dare.uva.nl/id/7f1bf220-8a2d-45ba-8402-a66f6c18a860) express some of the constraints that we now encode in the graph? Where the authors provide code, I want to see how they implemented these ideas.

For publication, I am considering conferences at MIPT and ITMO. I still need to look at journals.
