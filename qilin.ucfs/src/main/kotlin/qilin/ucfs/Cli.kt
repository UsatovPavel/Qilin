package qilin.ucfs

import java.io.File
import java.lang.management.ManagementFactory
import kotlin.system.exitProcess

/**
 * Command-line runner: Qilin Spark -> CI constraint graph -> UCFS points-to, with per-phase timings.
 *
 *   qilin.ucfs [--solver=plain|typed|typed-subset|ref|classify|none] [--out=<dir>] [--check-spark] [--metrics] -- <Qilin options...>
 *
 *  - plain    : UCFS, untyped field-sensitive points-to grammar (M3); `ucfs` is an alias
 *  - typed    : UCFS over the typed graph (Spark's filters as gates, M4), grammar v2 [TypedPointsToShared]
 *  - typed-subset : the same with grammar v1 [TypedPointsToGrammar] (one PT state per set of admitted tags)
 *  - ref      : worklist Andersen without type filter (reference for plain)
 *  - classify : plain + typed with each single Spark filter switched off; classifies plain's extra pairs
 *  - none     : Spark and export only
 *  --export-idr=<f.dot> : also write the interleaved-Dyck graph for cfl-idr-with-gll ([IdrExport]) and <f>.map.tsv
 *  --dump-pts=<file>    : write the solver's pairs as "var<TAB>alloc" vertex ids
 *  --reach-only  : UCFS reachability-only mode (only SPPF range nodes; same pairs, less memory)
 *  --reduce      : (typed/classify ablations) exact graph reduction before UCFS, see [TypedGraph.reduced]
 *  --solver=idr --idr-jar=<cfl-idr jar> [--idr-encoding=vf|vfpb|heappb] [--idr-grammar=parity|se|parityD|...]
 *               [--idr-set=under|over|ondemand] [--idr-xmx=16g] [--idr-andersen] : cfl-idr-with-gll on the exported graph (M7)
 *  --cs-oracle=<pattern> : (idr) also run Qilin's own analysis <pattern> (e.g. 2c) and classify the IDR pairs missing vs Spark
 *  --inject      : import the result into Qilin's PAG (timed phase `injectMs`, no metrics)
 *  --off=F1,F2   : (typed) switch off these Spark filters, see [TypedGraph.Filter]
 *  --lambda-model : Soot's LambdaMetafactory model for invokedynamic (off in Qilin by default; K1 of the Kotlin study)
 *  --no-pack : switch off Soot's local packers jb.ulp/jb.lp (K1); --jb-off=<p1,p2> : switch off these jb sub-phases
 *  --dump-frontend=<dir> : reachable methods, call graph edges, points-to of kcheck probes ([FrontendDump])
 *  --split-locals : every local of every body is split by DU-UD webs before the PAG is built ([SplitLocals], Kotlin study K4)
 *  --app=<p1;p2> : (--dump-frontend) class prefixes taken as application in jimple.txt and vars*.tsv (K3)
 *  --dump-pattern=<p> : (with --solver=none and --dump-frontend) Qilin's own analysis <p> instead of Spark, its dump and
 *                       Qilin's metrics; nothing else runs (Kotlin study K3)
 *  --check-spark : per-variable oracle against Spark (`reachingObjects`) + call graph derived from the result
 *  --metrics     : import the result into Qilin's PAG and print Qilin's SimplifiedEvaluator metrics
 *
 * Prints one `STATS {json}` line to stdout (and writes `<out>/stats.json`, `<out>/diffs.tsv` if --out is given).
 * Times are wall-clock milliseconds of this JVM; peak RSS is measured outside (`/usr/bin/time -v`).
 */
fun main(args: Array<String>) {
    val sep = args.indexOf("--")
    require(sep >= 0) { "usage: qilin.ucfs [--solver=plain|typed|typed-subset|ref|classify|none] [--out=<dir>] [--check-spark] [--metrics] -- <Qilin options>" }
    val own = args.take(sep)
    val qilinArgs = args.drop(sep + 1)
    val solver = (own.firstOrNull { it.startsWith("--solver=") }?.substringAfter("=") ?: "plain").let { if (it == "ucfs") "plain" else it }
    val out = own.firstOrNull { it.startsWith("--out=") }?.substringAfter("=")?.let { File(it) }
    val checkSpark = "--check-spark" in own || solver == "classify"
    val metrics = "--metrics" in own
    // --cs-oracle=<pattern> resets Qilin's scene to run a second analysis: everything that reads Spark's state runs before it
    val csOracle = own.any { it.startsWith("--cs-oracle=") }
    val reachOnly = "--reach-only" in own // UCFS keeps only SPPF range nodes (same results, less memory)
    val reduce = "--reduce" in own // exact offline variable substitution before UCFS-typed (TypedGraph.reduced)
    // --off=ALLOC,DISPATCH,... : typed solver with these Spark filters switched off (ablation in its own process)
    val off = own.firstOrNull { it.startsWith("--off=") }?.substringAfter("=")?.split(",")?.filter { it.isNotBlank() }
        ?.map { TypedGraph.Filter.valueOf(it) }?.toSet() ?: emptySet()

    val stats = LinkedHashMap<String, Any>()
    val diffLines = ArrayList<String>()
    stats["solver"] = solver
    stats["off"] = off.sorted().joinToString("+")
    stats["reduce"] = reduce.toString()
    stats["reachOnly"] = reachOnly.toString()
    stats["qilinArgs"] = qilinArgs.joinToString(" ")
    fun <T> phase(name: String, body: () -> T): T {
        val t0 = System.nanoTime()
        val r = body()
        stats["${name}Ms"] = (System.nanoTime() - t0) / 1_000_000
        println("PHASE ${name}Ms=${stats["${name}Ms"]}") // printed at once: survives a later OOM
        System.out.flush()
        return r
    }
    fun emit() { // may be called twice (partial + final): files are overwritten
        if ("--split-locals" in own) { stats["splitBodies"] = SplitLocals.bodies; stats["splitFailed"] = SplitLocals.failed }
        val heap = ManagementFactory.getMemoryMXBean().heapMemoryUsage
        stats["heapUsedMbAtEnd"] = heap.used / (1 shl 20)
        val json = stats.entries.joinToString(",", "{", "}") { (k, v) ->
            "\"$k\":" + if (v is Number) v.toString() else "\"" + v.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        }
        println("STATS $json")
        out?.let {
            it.mkdirs()
            File(it, "stats.json").writeText(json + "\n")
            File(it, "diffs.tsv").writeText((listOf("kind\tclass\tvar\tobject") + diffLines).joinToString("\n") + "\n")
        }
    }

    phase("sootSetup") { QilinSession.setUp(qilinArgs) }
    // --lambda-model (Kotlin study, K1): Soot models LambdaMetafactory for invokedynamic (Qilin's default turns it off,
    // driver/Main.java:112). Method bodies are built lazily by jb, so the option takes effect when set after the setup.
    if ("--lambda-model" in own) soot.options.Options.v().setPhaseOption("jb", "model-lambdametafactory:true")
    stats["lambdaModel"] = ("--lambda-model" in own).toString()
    // --no-pack (K1): no local packing in jb (Soot reuses one local for disjoint variables, e.g. a parameter and a call result,
    // which a flow-insensitive analysis then merges); Qilin's default keeps packing
    val jbOff = (if ("--no-pack" in own) listOf("jb.ulp", "jb.lp") else emptyList()) +
        (own.firstOrNull { it.startsWith("--jb-off=") }?.substringAfter("=")?.split(",")?.filter { it.isNotBlank() } ?: emptyList())
    for (ph in jbOff) soot.options.Options.v().setPhaseOption(ph, "enabled:false")
    // --original-names=false (K1): Soot jb use-original-names off (Qilin's default is on, driver/Main.java:111)
    if ("--original-names=false" in own) soot.options.Options.v().setPhaseOption("jb", "use-original-names:false")
    stats["jbOff"] = jbOff.joinToString("+")
    // --split-locals (K4): one PAG variable per DU-UD web instead of one per Jimple local (the frontend reuses locals, KD14/KD17)
    if ("--split-locals" in own) SplitLocals.install()
    stats["splitLocals"] = ("--split-locals" in own).toString()
    own.firstOrNull { it.startsWith("--app=") }?.substringAfter("=")?.let { a -> FrontendDump.extraApp = a.split(";").filter { it.isNotBlank() } }
    // --dump-pattern=<p> (K3): Qilin's own analysis <p> (CI-projected) is dumped like Spark in K1, with Qilin's metrics;
    // the export and the solvers below assume Spark's PAG, so the run ends here
    own.firstOrNull { it.startsWith("--dump-pattern=") }?.substringAfter("=")?.let { p ->
        require(solver == "none") { "--dump-pattern needs --solver=none" }
        val d = own.firstOrNull { it.startsWith("--dump-frontend=") }?.substringAfter("=") ?: error("--dump-pattern needs --dump-frontend=<dir>")
        stats["pattern"] = p
        val pta = phase("pattern") { QilinSession.runOwn(p) }
        phase("dumpFrontend") { FrontendDump.write(pta, File(d)) }
        stats["reachableMethods"] = pta.nakedReachableMethods.size
        stats["ciCallEdges"] = pta.callGraph.size()
        phase("patternMetrics") { for ((k, v) in PtsImport.qilinMetrics(pta)) stats["$p " + k.trimEnd(':')] = v }
        emit()
        exitProcess(0)
    }
    val pta = phase("spark") { QilinSession.runSpark() }
    // --dump-frontend=<dir> (K1): reachable methods, call graph edges and points-to of kcheck probes, see [FrontendDump]
    own.firstOrNull { it.startsWith("--dump-frontend=") }?.substringAfter("=")?.let { d -> phase("dumpFrontend") { FrontendDump.write(pta, File(d)) } }
    val pag = phase("export") { CiPag.build(pta) }
    val g = pag.graph
    stats["vertices"] = g.vertexCount
    stats["vars"] = g.varIds().size
    stats["allocs"] = g.allocIds().size
    stats["fields"] = g.fieldCount
    stats["edges"] = g.edges.size
    for (k in EdgeKind.values()) stats["edges_$k"] = g.count(k)
    stats["reachableMethods"] = pta.nakedReachableMethods.size
    stats["ciCallEdges"] = pta.callGraph.size()
    own.firstOrNull { it.startsWith("--export-idr=") }?.substringAfter("=")?.let { path ->
        val idr = phase("idrExport") { IdrExport.build(pta, pag).also { it.writeDot(File(path)) } }
        stats["idrEdges"] = idr.edges.size; stats["idrCallSites"] = idr.callSites
        for (p in listOf("normal", "op--", "cp--", "ob--", "cb--")) stats["idr_" + p.trimEnd('-')] = idr.count(p)
        stats["idrAlphaKinds"] = idr.edges.filter { it.label[1] == 'p' }.map { it.label }.toSet().size
        stats["idrBetaKinds"] = idr.edges.filter { it.label[1] == 'b' }.map { it.label }.toSet().size
    }
    println("GRAPH " + stats.filterKeys { it != "qilinArgs" }) // printed before solving: survives a later OOM
    System.out.flush()
    val sparkMetrics = if (metrics) phase("sparkMetrics") { PtsImport.qilinMetrics(pta) } else emptyMap()
    // Spark's sets are read once, before anything is imported into Qilin's PAG: every later comparison uses this snapshot
    // (reading reachingObjects after an import would compare a result with itself)
    val sparkSnap: Map<Int, Set<Int>> = if (checkSpark || csOracle) SparkCompare.sparkSets(pta, pag) else emptyMap()
    for ((k, v) in sparkMetrics) stats["spark " + k.trimEnd(':')] = v

    val variant = if (solver == "typed-subset") TypedPointsTo.Variant.SUBSET else TypedPointsTo.Variant.SHARED
    fun typed(off: Set<TypedGraph.Filter>, prefix: String): Map<Int, Set<Int>> {
        val tg = phase("${prefix}typedExport") { TypedGraph.build(pta, pag, off) }
        stats["${prefix}typedVertices"] = tg.vertexCount
        stats["${prefix}typedEdges"] = tg.edges.size
        stats["${prefix}tags"] = tg.tagCount
        stats["${prefix}gates"] = tg.gates.size
        stats["${prefix}droppedAllocs"] = tg.droppedAllocs
        val r = TypedPointsTo.solve(tg, variant = variant, reduce = reduce, reachOnly = reachOnly)
        if (reduce) { stats["${prefix}reducedStarts"] = r.reducedStarts; stats["${prefix}reducedEdges"] = r.reducedEdges }
        stats["${prefix}rsmStates"] = r.constraintStates
        stats["${prefix}ucfsGraphMs"] = r.graphMillis
        stats["${prefix}ucfsSolveMs"] = r.solveMillis
        stats["${prefix}sppfRoots"] = r.roots
        return r.pointsTo
    }
    fun plain(): Map<Int, Set<Int>> {
        val gr = PointsToGrammar(g.fieldCount)
        val input = phase("ucfsGraph") { UcfsPointsTo.inputGraph(g, gr, g.varIds()) }
        val roots = phase("ucfsSolve") { org.ucfs.parser.Gll.gll(gr.startState, input, reachabilityOnly = reachOnly).parse() }
        stats["sppfRoots"] = roots.size
        return UcfsPointsTo.pairsOf(roots, g)
    }

    val root = SparkCompare.rootId(pta, pag)
    val ignore = setOf(root)
    var andersen: Map<Int, Set<Int>>? = null
    if (solver == "classify") phase("classify") {
        // 1) typed with each single Spark filter off and with every filter off (= Andersen, grammar v2): these are
        //    cheap thanks to GSS sharing; their stats are written before the M3-grammar plain solve, which may OOM
        val spark = sparkSnap
        val ablated = LinkedHashMap<TypedGraph.Filter, Map<Int, Set<Int>>>()
        for (f in TypedGraph.Filter.values()) ablated[f] = typed(setOf(f), "no${f}_")
        val allOff = typed(TypedGraph.Filter.values().toSet(), "allOff_")
        andersen = allOff
        stats.putAll(SparkCompare.compare(spark, allOff, ignore).stats("andersen_"))
        val classes = SparkCompare.classify(spark, allOff, ablated, ignore)
        for ((cls, pairs) in classes) {
            stats["class_$cls"] = pairs.size
            for ((v, o) in pairs.take(5)) diffLines.add("extra\t$cls\t${describe(pag.nodes[v])}\t${describe(pag.nodes[o])}")
        }
        for (f in TypedGraph.Filter.values()) {
            val cf = SparkCompare.compare(spark, ablated.getValue(f), ignore)
            stats["no${f}_extraPairs"] = cf.diffs.sumOf { it.solverOnly.size }
            stats["no${f}_missingPairs"] = cf.diffs.sumOf { it.sparkOnly.size }
        }
        stats["plainM3"] = "pending"
        emit() // partial result, survives an OOM of the plain solve below
    }

    var queryVars: Set<Int>? = null
    val pts: Map<Int, Set<Int>>? = when (solver) {
        "plain" -> plain()
        "classify" -> if ("--skip-m3plain" in own) null else plain().also { stats["plainM3"] = "done" }
        "typed", "typed-subset" -> typed(off, "")
        // M13: hand-built RSM designs over the same typed graph (--rsm=v2|ft, --profile prints GLL work per RSM state)
        "rsm" -> {
            val design = own.firstOrNull { it.startsWith("--rsm=") }?.substringAfter("=") ?: "v2"
            val tg = phase("typedExport") { TypedGraph.build(pta, pag, off) }
            stats["typedVertices"] = tg.vertexCount; stats["typedEdges"] = tg.edges.size
            stats["tags"] = tg.tagCount; stats["gates"] = tg.gates.size; stats["rsm"] = design
            // --query=casts|receivers|sample:N: start only at the client's variables (demand-driven, advisor's point 6)
            val qv = own.firstOrNull { it.startsWith("--query=") }?.substringAfter("=")?.let { q ->
                phase("querySet") { QuerySets.of(q, pta, pag) }.also { stats["query"] = q; stats["queryVars"] = it.size }
            }
            queryVars = qv?.toSet()
            val r = RsmSolve.solve(tg, design, qv ?: tg.base.graph.varIds(), reduce, reachOnly, "--profile" in own, "--heap" in own)
            stats["rsmStates"] = r.states; stats["ucfsGraphMs"] = r.graphMillis; stats["ucfsSolveMs"] = r.solveMillis
            stats["sppfRoots"] = r.roots
            stats["ucfsSolveCpuMs"] = r.solveCpuMillis; stats["liveHeapMb"] = r.liveHeapMb
            println("PHASE ucfsSolveMs=${r.solveMillis}")
            println("PHASE ucfsSolveCpuMs=${r.solveCpuMillis}")
            r.pointsTo
        }
        "idr" -> {
            // export -> cfl-idr-with-gll (separate JVM) -> pairs -> points-to sets (M7)
            fun opt(k: String, d: String? = null) = own.firstOrNull { it.startsWith("--$k=") }?.substringAfter("=") ?: d ?: error("--$k required")
            val enc = IdrExport.Encoding.valueOf(opt("idr-encoding", "vf").uppercase())
            val grammar = opt("idr-grammar", "parity")
            val set = opt("idr-set", "under")
            val dir = out ?: kotlin.io.path.createTempDirectory("idr").toFile()
            val idr = phase("idrExport") { IdrExport.build(pta, pag, enc) }
            stats["idrEncoding"] = enc.name; stats["idrGrammar"] = grammar; stats["idrSet"] = set
            stats["idrVertices"] = idr.vertexCount; stats["idrEdges"] = idr.edges.size; stats["idrCallSites"] = idr.callSites
            stats["idrAlphaKinds"] = idr.edges.filter { it.label[1] == 'p' }.map { it.label }.toSet().size
            stats["idrBetaKinds"] = idr.edges.filter { it.label[1] == 'b' }.map { it.label }.toSet().size
            println("GRAPH-IDR " + stats.filterKeys { it.startsWith("idr") }); System.out.flush()
            val r = phase("idrSolve") { IdrRun.run(idr, File(opt("idr-jar")), grammar, dir, opt("idr-xmx", "16g")) }
            val under = IdrRun.pointsTo(idr, r.under)
            val over = r.over?.let { IdrRun.pointsTo(idr, it) }
            val od = r.onDemand?.let { IdrRun.pointsTo(idr, it) }
            fun n(m: Map<Int, Set<Int>>?) = m?.values?.sumOf { it.size } ?: -1
            stats["idrUnderPairs"] = r.underCount; stats["idrOverPairs"] = r.overCount; stats["idrOnDemandPairs"] = r.onDemand?.size ?: -1
            stats["idrUnderPts"] = n(under); stats["idrOverPts"] = n(over); stats["idrOnDemandPts"] = n(od)
            stats["idrUnderSubOver"] = r.over?.let { r.under.all { p -> p in it } }?.toString() ?: "-"
            stats["idrUnderSubOnDemand"] = r.onDemand?.let { r.under.all { p -> p in it } }?.toString() ?: "-"
            val sets = linkedMapOf("under" to under).apply { over?.let { put("over", it) }; od?.let { put("ondemand", it) } }
            val and = if ("--idr-andersen" in own) phase("refSolve") { ReferenceAndersenSolver.solve(g) } else null
            if (and != null) {
                fun sub(m: Map<Int, Set<Int>>) = m.all { (v, os) -> (and[v] ?: emptySet()).containsAll(os) }
                stats["idrUnderSubAndersen"] = sub(under).toString()
                over?.let { stats["idrOverSubAndersen"] = sub(it).toString() }
                od?.let { stats["idrOnDemandSubAndersen"] = sub(it).toString() }
                stats["andersenPts"] = n(and)
            }
            if (checkSpark) {
                val spark = sparkSnap
                val root = SparkCompare.rootId(pta, pag)
                for ((name, m) in sets) {
                    val c = SparkCompare.compare(spark, m, setOf(root))
                    stats.putAll(c.stats("${name}_vsSpark_"))
                    for (dd in c.diffs.take(8)) {
                        for (o in dd.sparkOnly.take(3)) diffLines.add("missing\t$name-vs-spark\t${describe(pag.nodes[dd.v])}\t${describe(pag.nodes[o])}")
                        for (o in dd.solverOnly.take(3)) diffLines.add("extra\t$name-vs-spark\t${describe(pag.nodes[dd.v])}\t${describe(pag.nodes[o])}")
                    }
                    if (and != null) {
                        val ca = SparkCompare.compare(g.varIds().associateWith { (and[it] ?: emptySet()) - root }, m, setOf(root))
                        stats.putAll(ca.stats("${name}_vsAndersen_"))
                    }
                }
            }
            // --cs-oracle=<pattern>: Qilin's own context-sensitive analysis (CI-projected) as a second oracle; every pair
            // that the IDR set misses w.r.t. Spark is classified by whether that analysis misses it too
            own.firstOrNull { it.startsWith("--cs-oracle=") }?.substringAfter("=")?.let { pat ->
                val spark = sparkSnap
                val root = SparkCompare.rootId(pta, pag)
                val byNew = HashMap<Any, Int>()
                for (o in g.allocIds()) (pag.nodes[o] as? qilin.core.pag.AllocNode)?.newExpr?.let { byNew[it] = o }
                val metricsBefore = LinkedHashMap<String, Map<String, String>>()
                if (metrics) for ((name, m) in sets) { PtsImport.inject(pta, pag, m); metricsBefore[name] = PtsImport.qilinMetrics(pta) }
                val pta2 = phase("csOracle") { QilinSession.runPattern(pat) }
                val cs = HashMap<Int, Set<Int>>()
                // a variable of our graph without a node in the 2c PAG, or a 2c object without a counterpart in our graph,
                // makes the 2c verdict unknown for that variable (never "absent in 2c")
                val unknownVars = HashSet<Int>()
                var unmappedVars = 0; var unmappedObjs = 0
                for (v in g.varIds()) {
                    val n = pag.nodes[v] as? qilin.core.pag.VarNode ?: continue
                    val n2 = pta2.pag.findValNode(n.variable)
                    if (n2 == null) { unmappedVars++; unknownVars.add(v); continue }
                    val objs = HashSet<Int>()
                    for (a in pta2.reachingObjects(n2).toCIPointsToSet().toCollection()) {
                        val o = byNew[a.newExpr]
                        if (o == null) { unmappedObjs++; unknownVars.add(v) } else objs.add(o)
                    }
                    cs[v] = objs
                }
                stats["csOracle"] = pat; stats["csUnmappedVars"] = unmappedVars; stats["csUnmappedObjs"] = unmappedObjs
                stats["csUnknownVars"] = unknownVars.size
                stats.putAll(SparkCompare.compare(spark.filterKeys { it !in unknownVars }, cs.mapValues { it.value - root }, setOf(root)).stats("cs_vsSpark_"))
                for ((name, m) in sets) {
                    var missAlsoCs = 0; var missNotCs = 0; var extraInCs = 0; var extraNotCs = 0; var missUnknown = 0; var extraUnknown = 0
                    for (v in g.varIds()) {
                        val sp = spark[v] ?: emptySet(); val mine = (m[v] ?: emptySet()) - root; val c = cs[v] ?: emptySet()
                        if (v in unknownVars) { missUnknown += (sp - mine).size; extraUnknown += (mine - sp).size; continue }
                        for (o in sp - mine) {
                            if (o in c) { missNotCs++; if (missNotCs <= 5) diffLines.add("missing-but-in-$pat\t$name\t${describe(pag.nodes[v])}\t${describe(pag.nodes[o])}") }
                            else { missAlsoCs++; if (missAlsoCs <= 5) diffLines.add("missing-also-in-$pat\t$name\t${describe(pag.nodes[v])}\t${describe(pag.nodes[o])}") }
                        }
                        for (o in mine - sp) { if (o in c) extraInCs++ else extraNotCs++ }
                    }
                    stats["${name}_missingAlsoMissingInCs"] = missAlsoCs; stats["${name}_missingButInCs"] = missNotCs
                    stats["${name}_extraInCs"] = extraInCs; stats["${name}_extraNotInCs"] = extraNotCs
                    stats["${name}_missingCsUnknown"] = missUnknown; stats["${name}_extraCsUnknown"] = extraUnknown
                    stats["${name}_vsCs_varsEqual"] = g.varIds().count { v -> v !in unknownVars && ((m[v] ?: emptySet<Int>()) - root) == (cs[v] ?: emptySet<Int>()) }
                }
                for ((name, mm) in metricsBefore) for ((k, v) in mm) stats["$name " + k.trimEnd(':')] = v
            }
            if (metrics && !csOracle) for ((name, m) in sets) {
                PtsImport.inject(pta, pag, m)
                for ((k, v) in PtsImport.qilinMetrics(pta)) stats["$name " + k.trimEnd(':')] = v
            }
            when (set) { "under" -> under; "over" -> over ?: error("no over list for $grammar"); "ondemand" -> od ?: error("ondemand needs parityD"); else -> error("--idr-set") }
        }
        "ref" -> phase("refSolve") { ReferenceAndersenSolver.solve(g) }
        "none" -> null
        else -> error("unknown solver $solver")
    }
    if (pts != null) stats["pairs"] = pts.values.sumOf { it.size }
    // --dump-pts=<file>: "var<TAB>alloc" vertex-id pairs of the solver's result (for external comparisons, M6/M7)
    own.firstOrNull { it.startsWith("--dump-pts=") }?.substringAfter("=")?.let { path ->
        File(path).bufferedWriter().use { w -> pts?.forEach { (v, os) -> os.forEach { o -> w.write("$v\t$o\n") } } }
    }
    if (andersen != null && pts != null) {
        fun norm(m: Map<Int, Set<Int>>) = m.mapValues { it.value - root }.filterValues { it.isNotEmpty() }
        stats["allOffEqualsPlain"] = norm(pts) == norm(andersen!!)
    }
    if (checkSpark && pts != null && !csOracle) phase("compare") {
        val spark = queryVars?.let { q -> sparkSnap.filterKeys { it in q } } ?: sparkSnap // demand mode: compare the queried variables
        val c = SparkCompare.compare(spark, pts, ignore)
        stats.putAll(c.stats("oracle_"))
        // examples: up to 20 differing variables with their differing objects
        for (d in c.diffs.take(20)) {
            for (o in d.sparkOnly.take(5)) diffLines.add("missing\t-\t${describe(pag.nodes[d.v])}\t${describe(pag.nodes[o])}")
            for (o in d.solverOnly.take(5)) diffLines.add("extra\t-\t${describe(pag.nodes[d.v])}\t${describe(pag.nodes[o])}")
        }
        if (queryVars == null) {
        val cg = SparkCompare.derivedCallGraph(pta, pag, pts)
        stats["cg_sites"] = cg.sites; stats["cg_sparkEdges"] = cg.sparkEdges; stats["cg_derivedEdges"] = cg.derivedEdges
        stats["cg_missing"] = cg.missing; stats["cg_extra"] = cg.extra; stats["cg_sitesDiffer"] = cg.sitesDiffer
        stats["cg_sparkPoly"] = cg.sparkPoly; stats["cg_derivedPoly"] = cg.derivedPoly
        }

    }
    // --inject: import the result into Qilin's PAG without computing metrics (timed phase for benchmarks, M5)
    if ("--inject" in own && pts != null && !csOracle) phase("inject") { PtsImport.inject(pta, pag, pts) }
    if (metrics && pts != null && !csOracle) phase("import") { // after --cs-oracle the scene is reset: metrics were taken before
        PtsImport.inject(pta, pag, pts)
        for ((k, v) in PtsImport.qilinMetrics(pta)) stats["$solver " + k.trimEnd(':')] = v
    }
    emit()
    exitProcess(0) // Qilin/Soot may leave non-daemon threads
}
