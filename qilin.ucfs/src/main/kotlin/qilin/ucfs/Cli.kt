package qilin.ucfs

import java.io.File
import java.lang.management.ManagementFactory
import kotlin.system.exitProcess

/**
 * Command-line runner: Qilin Spark -> CI constraint graph -> UCFS points-to, with per-phase timings.
 *
 *   qilin.ucfs [--solver=ucfs|typed|ref|none] [--out=<dir>] [--check-spark] -- <Qilin options...>
 *
 * Prints one `STATS {json}` line to stdout (and writes `<out>/stats.json` if --out is given).
 * Times are wall-clock milliseconds of this JVM; peak RSS is measured outside (`/usr/bin/time -v`).
 */
fun main(args: Array<String>) {
    val sep = args.indexOf("--")
    require(sep >= 0) { "usage: qilin.ucfs [--solver=ucfs|typed|ref|none] [--out=<dir>] [--check-spark] -- <Qilin options>" }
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

    val pts: Map<Int, Set<Int>>? = when (solver) {
        "ucfs" -> {
            val r = UcfsPointsTo.solve(g)
            stats["ucfsGraphMs"] = r.graphMillis
            stats["ucfsSolveMs"] = r.solveMillis
            stats["sppfRoots"] = r.roots.size
            r.pointsTo
        }
        "ref" -> phase("refSolve") { ReferenceAndersenSolver.solve(g) }
        "typed" -> {
            val tg = phase("typedExport") { TypedGraph.build(pta, pag) }
            stats["typedVertices"] = tg.vertexCount
            stats["typedEdges"] = tg.edges.size
            stats["tags"] = tg.tagCount
            stats["gates"] = tg.gates.size
            stats["droppedAllocs"] = tg.droppedAllocs
            val r = TypedPointsTo.solve(tg)
            stats["constraintStates"] = r.constraintStates
            stats["ucfsGraphMs"] = r.graphMillis
            stats["ucfsSolveMs"] = r.solveMillis
            stats["sppfRoots"] = r.roots
            r.pointsTo
        }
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
