# Progress report 2

## It is thoughts, not report

## Harness

We merged all three repositories (Qilin, CFL-IDR and UCFS) into [one](https://github.com/UsatovPavel/Qilin/pull/17) to keep development in one place and check the contracts in CI.
Each PR still concerns only one of the three projects.

## Incremental GLL

We implemented incremental GLL. It's incremental in two ways.

- If we [drop edges](https://github.com/UsatovPavel/Qilin/pull/29), we don't recalculate paths that don't depend on those edges.
- If we've already calculated reachability for `{A, B}` and then get `{B, C, D}` for the same vertex, we [continue the calculation](https://github.com/UsatovPavel/Qilin/pull/33) only for `{C, D}`.

We added some other optimizations. I'm not writing about them now because there's no end in sight.

## Benchmark problem

[Farmer](https://github.com/UsatovPavel/Qilin/blob/b8a78b33fb474693660a4ae4034e5d4420a965a1/qilin/qilin.ucfs/docs/BENCHMARK.md#cfl-idr--qilin-microbenchmarks-and-farmer) took about four seconds. On [other NJR graphs](https://github.com/UsatovPavel/Qilin/blob/b8a78b33fb474693660a4ae4034e5d4420a965a1/qilin/qilin.ucfs/docs/BENCHMARK.md#cfl-idr-after-s-2c--filtered-spark-graph), we ran out of memory or time. Most of the vertices came from the Java runtime. We decided to limit the depth of calls from the program into the Java libraries. At depth five, CFL-IDR finished. We'll use graphs with [limited call depth](https://github.com/UsatovPavel/Qilin/blob/b8a78b33fb474693660a4ae4034e5d4420a965a1/qilin/qilin.ucfs/docs/drafts/state-of-coursework.md#code-state) for benchmarks.

---

I've already written a [recap of what we did](https://github.com/UsatovPavel/Qilin/issues/56#issuecomment-8153978529) in the issue.

Let's spend a day thinking without AI.

We have GLL. We made it incremental. So I guess we've done everything.

Then there are static fields. We still haven't come up with an optimization that works for them.

I need to look at the math.

I started the optimization pipeline again. Why do I expect it to work? The code gets harder to understand. Well, at least the numbers should go down. Where I really notice it is in the architecture. There are so many extra constructs now. The spec no longer describes what we have.

Hmm. Honestly, AI isn't great as the driving force here.

What if I use my own head? Take a closer look at the actual graph we're converting. Come up with the conversion rules myself instead of nodding along with the AI. It's a bit like pair programming now. I'm told how to write the code, and I just say OK. I'd like to switch roles and tell the AI what to do. I need to be more specific than “Here's the workflow. Go optimize.”

“RAM, time, three repositories to split the PRs between.” There's nothing about the problem itself in [FLOW.md](https://github.com/UsatovPavel/Qilin/blob/b8a78b33fb474693660a4ae4034e5d4420a965a1/qilin/FLOW.md). I need to write some documents and decide what to study.

We can group optimizations by where they apply (GLL, CFL-IDR or the Qilin module).

I don't want to change Spark, the part of Qilin we get the graph from. It would make it harder to get a PR accepted in Qilin, and Spark is already a well-established solution.

How much do I trust each part of the solution? How willing am I to change it?

- **CFL-IDR.** One person worked on it. It's based on one paper on reachability. Lots of room for improvement. We could replace it. We could take another paper, put together a few algorithms and compare them. UCFS is general enough anyway. There's a good chance something else would be faster. Then again, we've already looked at this and didn't find an improvement.

  We need to look at other options. We're considering running it after `s-2c`. Then it matters less how many pairs it rules out. It's enough to rule out one more pair from Qilin's answer.
- **GLL.** Several people worked on it. One paper. Some room for improvement.
- **Qilin.** Lots of people worked on it. A publication. I remember it having 64 stars. This one looks hard to improve.

We have DaCapo and NJR. Farmer → small NJR programs → DaCapo. There's no point in picking NJR programs heavier than DaCapo.

Describe how we build the graph we need (me).

Move to SootUp (AI).

## Scientific contribution

First, it turned out we couldn't express it with a balanced grammar on the graph as it was. Alexey had a [partially balanced grammar](https://github.com/UsatovPavel/Qilin/pull/22). When we used a balanced one, the [loops](https://github.com/UsatovPavel/Qilin/blob/b8a78b33fb474693660a4ae4034e5d4420a965a1/qilin/qilin.ucfs/docs/REPORT_PROGRESS.md#problem) gave us about ten times as many edges. I thought that since the solver was general, we could express any analysis missing from Qilin. That hasn't worked out. Qilin has a graph, but the whole graph isn't there from the start. Qilin builds it as needed. Spark's formulation of the problem includes a set of operations. It doesn't give us a graph we can just feed to UCFS.

Right now I don't think we have any advantage over `s-2c`. Certainly not in time.

Where it runs to completion, the precision looks about the same to me. What's new is that we can supply our own grammar to analyze the graph.

## Conferences

The conferences at MIPT and ITMO look suitable.

Look at journals (me and AI).

## Resources

Where can I get enough RAM for the runs?

Locally, I'm limited to 64 GB.

What do cloud providers offer?

For the final measurements, I'd like to know for sure what resources I can count on.

As far as I know, I can't get even one CPU from Sber.

Yandex gives me very little too.

Maybe try a provider in China? Somewhere I can register without getting banned.

Amazon banned me.

I've forgotten how to think without an LLM. Hmm. There are smart people working on this. What do they think? What do they write? Well, I've read the papers. They came up with some analyses. What did they base them on? In one paper they had a language and built a family of analyses around it. Maybe the research here is to come up with a set of graph conversions. What properties do we care about? Speed and precision.

In the [Qilin paper](https://drops.dagstuhl.de/storage/00lipics/lipics-vol222-ecoop2022/LIPIcs.ECOOP.2022.30/LIPIcs.ECOOP.2022.30.pdf#page=19), they say they made Qilin faster than Doop, the previous framework. They also added a lot of ways to approximate the answer. That's really the feature. A task for the AI would be to work out what approximations we could use. Why is it so easy to do this in Qilin and so hard for us? As I remember it, `2c` ran out of memory or took two hours on some DaCapo graphs. With `s-`, it took five minutes. We can't seem to come up with an approximation algorithm of our own.

On-the-fly graph construction. Qilin does it. I don't like that GLL doesn't work that way for us. Now that we've made it incremental, could we add one method at a time, with its body, and recalculate? Java doesn't load everything at once at runtime either. It loads things as it needs them. Maybe if we did that, we wouldn't keep running out of memory.

They write about “Iterative Constraint Solving via Difference Propagation.” Sounds like the same thing again.

I wonder why Qilin doesn't keep running out of memory or time. Do its data structures take up less memory? Or is it a matter of throughput? That brings me back to runtime.

Why does [Table 5](https://drops.dagstuhl.de/storage/00lipics/lipics-vol222-ecoop2022/LIPIcs.ECOOP.2022.30/LIPIcs.ECOOP.2022.30.pdf#page=21) give 23 seconds for Qilin's `S-2obj` on luindex when I remember getting about five minutes here? They get 25 seconds for `2obj`, and I remember hitting memory or time limits. I suspect we're running the benchmarks wrong. It should be faster.

[“We have excluded jython and hsqldb since their context sensitive analyses do not scale due to overly conservative handling of Java reflection.”](https://drops.dagstuhl.de/storage/00lipics/lipics-vol222-ecoop2022/LIPIcs.ECOOP.2022.30/LIPIcs.ECOOP.2022.30.pdf#page=20) So if a benchmark is slow for them and for us too, can we just leave it out?

The lower bound from the paper is worth mentioning if it differs from our upper bound.

The paper says Qilin supports `S-kOBJ`. Does that mean we can go beyond two and get something more precise than `s-2o`?

I wonder if they got the algorithm right the first time. I have no idea how people come up with anything decent. I've already churned out a thousand commits of AI slop through this pipeline. I don't think there's a universal solution.

How does Qilin handle static fields in context-sensitive analyses? Why don't they have the problem of adding loops?

It's a shame about support for Java 8 in Qilin. Java 8 is such a basic version. But that's outside our task. The engine is too big.

The first sentence of the [CFL-IDR paper](https://doi.org/10.1007/s10009-025-00787-0) says that interleaved Dyck reachability is a standard way to formulate all sorts of context- and field-sensitive static analyses as graph problems. That's exactly what we found didn't work for us as stated.

I'm reading [this paper](https://doi.org/10.1145/3798270). The authors work on chaining, basically merging consecutive edges `a` and `b` into one edge. They say we can use it to analyze fields in Java. I'm mostly reading it for my own education. They took a graph, figured out what they could do with it and tried the optimization on large inputs. Why don't we take our graph and come up with something too?

They ran their experiments on a server with two 12-core Intel Xeon CPUs at 3 GHz and 2 TB of memory. I definitely need to look for more RAM.

I read some more. Papers come with artifacts. Does that mean that for a lot of these papers I can just download the code and look at it? If so, and we haven't done it yet, we should do it for all the important papers and publish what we find.

I'd better read the first section of [Practical General Top-Down Parsers](https://www.dare.uva.nl/id/7f1bf220-8a2d-45ba-8402-a66f6c18a860) by Afroozeh and Izmaylova (2019) myself.

Actually, it's about a parser based on GLL. The GLL implementation we're looking at uses the same SPPF and GSS, though.

It's interesting that they took context-free grammars, added constraints and got data-dependent grammars. They say that makes things easier to express. In a way, we're also trying to get something data-dependent for Java out of the context-free grammars in CFL-IDR.

## To sum up

Get the AI to answer these questions.

Finish development next week. No more increments.
