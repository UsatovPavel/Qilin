package qilin.ucfs

import java.io.File
import java.lang.management.ManagementFactory
import kotlin.system.exitProcess

/**
 * Command-line runner: Qilin Spark -> CI constraint graph -> UCFS points-to, with per-phase timings.
 *
 *   qilin.ucfs [--solver=ucfs|ref|none] [--out=<dir>] [--check-spark] -- <Qilin options...>
 *
 * Prints one `STATS {json}` line to stdout (and writes `<out>/stats.json` if --out is given).
 * Times are wall-clock milliseconds of this JVM; peak RSS is measured outside (`/usr/bin/time -v`).
 */
fun main(args: Array<String>) {
    val sep = args.indexOf("--")
    require(sep >= 0) { "usage: qilin.ucfs [--solver=ucfs|ref|none] [--out=<dir>] [--check-spark] -- <Qilin options>" }
    val own = args.take(sep)
    val qilinArgs = args.drop(sep + 1)
    val solver = own.firstOrNull { it.startsWith("--solver=") }?.substringAfter("=") ?: "ucfs"
    val out = own.firstOrNull { it.startsWith("--out=") }?.substringAfter("=")?.let { File(it) }
    val checkSpark = "--check-spark" in own

    val stats = LinkedHashMap<String, Any>()
    stats["solver"] = solver
    stats["qilinArgs"] = qilinArgs.joinToString(" ")
    fun <T> phase(name: String, body: () -> T): T {
        val t0 = System.nanoTime()
        val r = body()
        stats["${name}Ms"] = (System.nanoTime() - t0) / 1_000_000
        println("PHASE ${name}Ms=${stats["${name}Ms"]}") // printed at once: survives a later OOM
        System.out.flush()
        return r
    }

    phase("sootSetup") { QilinSession.setUp(qilinArgs) }
    val pta = phase("spark") { QilinSession.runSpark() }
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
    println("GRAPH " + stats.filterKeys { it != "qilinArgs" }) // printed before solving: survives a later OOM
    System.out.flush()

    val pts: Map<Int, Set<Int>>? = when (solver) {
        "ucfs" -> {
            val gr = PointsToGrammar(g.fieldCount)
            val input = phase("ucfsGraph") { UcfsPointsTo.inputGraph(g, gr, g.varIds()) }
            val roots = phase("ucfsSolve") { org.ucfs.parser.Gll.gll(gr.startState, input).parse() }
            stats["sppfRoots"] = roots.size
            UcfsPointsTo.pairsOf(roots, g)
        }
        "ref" -> phase("refSolve") { ReferenceAndersenSolver.solve(g) }
        "none" -> null
        else -> error("unknown solver $solver")
    }
    if (pts != null) stats["pairs"] = pts.values.sumOf { it.size }

    if (checkSpark && pts != null) phase("compare") {
        var sparkPairs = 0L
        var missing = 0L
        var extra = 0L
        var varsDiffer = 0
        for (v in g.varIds()) {
            val spark = pta.reachingObjects(pag.nodes[v]).toCIPointsToSet().toCollection().map { pag.idOf(it) }.toSet()
            val mine = pts[v] ?: emptySet()
            sparkPairs += spark.size
            missing += spark.count { it !in mine }
            extra += mine.count { it !in spark }
            if (spark != mine) varsDiffer++
        }
        stats["sparkPairs"] = sparkPairs
        stats["sparkNotInSolver"] = missing
        stats["solverNotInSpark"] = extra
        stats["varsDiffer"] = varsDiffer
    }
    val heap = ManagementFactory.getMemoryMXBean().heapMemoryUsage
    stats["heapUsedMbAtEnd"] = heap.used / (1 shl 20)
    val json = stats.entries.joinToString(",", "{", "}") { (k, v) ->
        "\"$k\":" + if (v is Number) v.toString() else "\"" + v.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }
    println("STATS $json")
    out?.let { it.mkdirs(); File(it, "stats.json").writeText(json + "\n") }
    exitProcess(0) // Qilin/Soot may leave non-daemon threads
}
