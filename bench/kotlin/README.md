# Kotlin microbenchmarks

This branch preserves the K4 Qilin implementation at `1df4e13`. The historical
build uses UCFS `30c19a4` in a sibling checkout named `UCFS` or supplied with
`-PucfsDir`. The programs below can be built independently of both projects.

| Sources | Kotlin | Java | Purpose |
|---|---:|---:|---|
| [K-micro](micro/) | 28 | 11 | Lambdas, captures, coroutines, lowering and Java controls |
| [Additional K3/K4 cases](k3/micro/) | 23 | 10 | Paired programs, probes on named locals and worked examples |

Each directory contains a main class name in `MAIN` and reference facts in
`expected.tsv`. The calls to [Check.key](kcheck/kcheck/Check.java) mark values
for points-to queries. See [m02capture](micro/m02capture/) for two lambdas
that capture different objects. The [pairs](k3/pairs.tsv), [named-local
variants](k3/pairs-v.tsv) and [examples](k3/pairs-x.tsv) refer to both trees.

## Build and run

Use Bash 4+, JDK 21 on PATH, Kotlin 2.4.21 and kotlinx-coroutines-core-jvm
1.11.0. From this directory, set the paths for your installation.

```bash
export KOTLIN_HOME=/path/to/kotlinc
export COROUTINES_JAR=/path/to/kotlinx-coroutines-core-jvm-1.11.0.jar
export RUN_JAVA=/path/to/jdk-11/bin/java
./build_micro.sh m02capture j02capture s01sync jh01store
VARIANT=class ./build_micro.sh m02capture
```

Omit program names to build all 72 cases. Keep programs separate because
several variants share fully qualified class names. Each run selects one compiler
variant (`indy` by default, `class`, `nodefault`, `classnd` or `noassert`) and
writes JVM 8 bytecode to `build/<variant>/<program>/classes`. The script
checks that the programs run. Comparing static analysis results with the
reference facts is a separate step.

## Historical limitation

K4's `QilinSession.runOwn` calls `pureRun()`, skipping preanalysis for staged
analyses. The original K3/K4 runs labelled `s-2c` and `2o+D` cannot be used
as measurements of those Qilin configurations.
