package qilin.ucfs.ucfs

import qilin.ucfs.graph.TypedGraph
import qilin.ucfs.model.RsmResult
import qilin.ucfs.benchmark.RsmProfile
import org.ucfs.parser.Gll

object RsmSolve {


    /** heap: System.gc() before building the input graph and right after parse (GLL structures still alive); liveHeapMb = difference */
    fun solve(tg0: TypedGraph, design: String, vars: Collection<Int>, reduce: Boolean, reachOnly: Boolean, profile: Boolean,
              heap: Boolean = false): RsmResult {
        val rt = Runtime.getRuntime()
        fun used(): Long { System.gc(); System.gc(); return rt.totalMemory() - rt.freeMemory() }
        val (tg, rep) = if (reduce) tg0.reduced() else tg0 to IntArray(tg0.vertexCount) { it }
        val heap0 = if (heap) used() else 0L
        val t0 = System.nanoTime()
        val d = RSM_Provider.design(design, tg)
        val repVars = vars.map { rep[it] }.distinct()
        val input = RsmInputGraph.build(tg, d, RsmInputGraph.starts(tg, d, repVars))
        val t1 = System.nanoTime()
        val mx = java.lang.management.ManagementFactory.getThreadMXBean()
        val c1 = mx.currentThreadCpuTime
        // Only full GLL exposes the descriptors needed for profiling.
        val useReachOnly = reachOnly && !profile
        if (reachOnly && profile) {
            System.err.println("Using full GLL because --profile needs the parser context")
        }
        val gll = Gll.gll(d.startState, input, reachabilityOnly = useReachOnly)
        val roots = gll.parse()
        val t2 = System.nanoTime()
        val c2 = mx.currentThreadCpuTime
        val live = if (heap) (used() - heap0) / (1024 * 1024) else -1L
        if (heap) println("PHASE liveHeapMb=$live")
        if (profile) RsmProfile.report(gll, d)
        val nBase = tg.base.nodes.size
        // after a rewrite (M14 Cut-Shortcut) the reduction may pick a shadow vertex as the representative of a variable
        val repSet = repVars.toHashSet()
        val byRep = HashMap<Int, MutableSet<Int>>()
        for (r in roots) {
            val range = r.inputRange ?: continue
            val (v, o) = if (d.rootsFromVariables) range.from to range.to else range.to to range.from
            if ((v >= nBase && v !in repSet) || tg.isAlloc(v)) continue // shadow vertex that represents no variable, or not a variable
            check(tg.isAlloc(o)) { "root must pair a variable with an allocation vertex: $range" }
            byRep.getOrPut(v) { HashSet() }.add(o)
        }
        val res = HashMap<Int, Set<Int>>()
        for (v in vars) byRep[rep[v]]?.let { res[v] = it }
        return RsmResult(res, (t1 - t0) / 1_000_000, (t2 - t1) / 1_000_000, d.states, roots.size, (c2 - c1) / 1_000_000, live, reachOnly = useReachOnly)
    }
}
