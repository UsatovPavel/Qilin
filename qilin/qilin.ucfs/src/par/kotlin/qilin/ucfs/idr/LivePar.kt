package qilin.ucfs.idr

import java.util.BitSet
import java.util.IdentityHashMap
import qilin.core.PTA
import qilin.core.builder.ArrayCopies
import qilin.core.builder.CallGraphBuilder
import qilin.core.pag.AllocNode
import qilin.core.pag.ContextVarNode
import qilin.core.pag.VarNode
import qilin.core.pag.VirtualCallSite
import qilin.core.solver.Solver
import qilin.pta.tools.Spark
import qilin.ucfs.QilinSession
import qilin.ucfs.graph.EdgeKind
import qilin.ucfs.graph.ImportedGraph
import qilin.ucfs.results.PointsToSetsImport
import soot.ArrayType
import soot.MethodOrMethodContext
import soot.SootMethod
import soot.jimple.toolkits.callgraph.CallGraph
import soot.jimple.toolkits.callgraph.Edge
import soot.util.queue.ChunkedQueue

/**
 * Experimental VF driver. The empty-context Qilin front end loads methods and resolves calls.
 * PAR supplies receiver objects. No Spark propagation or precomputed call graph is used.
 * This only models ordinary calls. It does not replace Qilin's exception and native models.
 */
object LivePar {
    data class Result(val pta: PTA, val graph: ImportedGraph, val answer: Map<Int, Set<Int>>)

    private class FrontEnd : Spark() {
        override fun createCallGraphBuilder() = Calls(this)

        // The usual PTA accessors cache their first snapshot. Here the next round
        // must see edges to already known methods as well as newly loaded bodies.
        override fun getNakedReachableMethods() = reachableMethods.mapTo(linkedSetOf()) { it.method() }
        override fun getCallGraph() = (cgb as Calls).snapshot()
    }

    private class Calls(pta: PTA) : CallGraphBuilder(pta) {
        var trace: ((String) -> Unit)? = null
        var round = 0
        private val sites = linkedMapOf<VirtualCallSite, Int>()
        private val heapIds = IdentityHashMap<AllocNode, Int>()
        private var resolving: Request? = null
        val edgeCount get() = calledges.size

        override fun recordVirtualCallSite(receiver: VarNode, site: VirtualCallSite): Boolean {
            if (!super.recordVirtualCallSite(receiver, site)) return false
            sites[site] = sites.size
            trace?.invoke("site $round site=${sites.getValue(site)} ${site.unit}")
            return true
        }

        override fun handleCallEdge(edge: Edge) {
            val old = calledges.size
            super.handleCallEdge(edge)
            if (calledges.size == old) return
            val log = trace ?: return
            val req = resolving
            val origin = if (req == null) "static/implicit" else
                "site=${sites.getValue(req.site)} object=${req.heap} receiver=${req.site.recNode()} ctx=${req.site.container().context()}"
            log("edge $round $origin caller=${edge.src()} target=${edge.tgt()}")
        }

        fun snapshot() = CallGraph().apply {
            for (edge in calledges) addEdge(Edge(edge.src(), edge.srcUnit(), edge.tgt(), edge.kind()))
        }

        fun requests(
            graph: ImportedGraph,
            answer: Map<Int, Set<Int>>,
            seen: MutableMap<VirtualCallSite, BitSet>,
        ): List<Request> {
            // The import can renumber a heap. Translate this snapshot once so
            // every site can test the same stable bit for that allocation.
            val ids = IntArray(graph.nodes.size)
            for ((i, node) in graph.nodes.withIndex()) {
                if (node is AllocNode) ids[i] = heapIds.getOrPut(node) { heapIds.size }
            }
            val fresh = ArrayList<Request>()
            for ((site, number) in sites) {
                val receiver = site.recNode()
                val base = (receiver as? ContextVarNode)?.base() ?: receiver
                val id = graph.idOf(base)
                val heaps = answer[id].orEmpty()
                if (heaps.isEmpty()) {
                    trace?.invoke("empty $round site=$number id=$id")
                    continue
                }
                val processed = seen.getOrPut(site) { BitSet() }
                for (obj in heaps) {
                    val bit = ids[obj]
                    if (processed[bit]) continue
                    processed.set(bit)
                    fresh.add(Request(site, graph.nodes[obj] as AllocNode))
                }
            }
            return fresh
        }

        fun resolve(request: Request) {
            resolving = request
            try {
                dispatch(pta.parameterize(request.heap, pta.emptyContext()) as AllocNode, request.site)
            } finally {
                resolving = null
            }
        }
    }

    private data class Request(val site: VirtualCallSite, val heap: AllocNode)

    // A variable defined solely by a single array allocation cannot denote a
    // different array in this snapshot. A store uses its base without defining it.
    // Rebuild on every round, as a new call edge can invalidate this evidence.
    private fun transfers(graph: ImportedGraph, export: IdrExport): FieldTransfers {
        val definitions = IntArray(graph.nodes.size) { -1 }
        for (edge in graph.edges) {
            if (edge.kind == EdgeKind.STORE) continue
            val obj = graph.nodes[edge.src] as? AllocNode
            definitions[edge.dst] = if (definitions[edge.dst] == -1 && edge.kind == EdgeKind.ALLOC &&
                obj != null && obj.type is ArrayType && !ArrayCopies.isCopy(obj)
            ) edge.src else -2
        }
        // A join is safe to specialize only if every definition copies a
        // directly allocated array. One unknown input keeps the whole fallback.
        val joins = HashMap<Int, MutableSet<Int>?>()
        for (edge in graph.edges) {
            if (edge.kind == EdgeKind.STORE || definitions[edge.dst] != -2) continue
            val obj = definitions[edge.src]
            if (edge.kind != EdgeKind.ASSIGN || obj < 0) joins[edge.dst] = null
            else if (edge.dst !in joins) joins[edge.dst] = linkedSetOf(obj)
            else joins[edge.dst]?.add(obj)
        }
        return FieldTransfers.group(export.vertexCount, export.edges, true) { base ->
            val allocation = definitions[base]
            if (allocation >= 0) setOf(allocation) else joins[base]
        }
    }

    fun solve(trace: ((String) -> Unit)? = null): Result {
        val front = FrontEnd()
        val loader = Solver(front)
        val calls = front.cgb as Calls
        calls.trace = trace
        val queue = ChunkedQueue<MethodOrMethodContext>()
        val pending = queue.reader()
        calls.setRMQueue(queue)
        calls.initReachableMethods()
        val seen = HashMap<VirtualCallSite, BitSet>()
        while (true) {
            var bodies = 0
            while (pending.hasNext()) {
                val method = pending.next()
                trace?.invoke("body ${calls.round} ${method.method()}")
                loader.processStmts(listOf(method).iterator())
                bodies++
            }
            val graph = ImportedGraph.build(front)
            val export = IdrExport.build(front, graph)
            val transfers = transfers(graph, export)
            val start = System.nanoTime()
            val raw = PartialCallPar().pointsTo(export, transfers)
            val answer = ReceiverTypes.filter(graph, raw)
            val resolved = System.nanoTime()
            val requests = calls.requests(graph, answer, seen)
            val priorEdges = calls.edgeCount
            for (request in requests) calls.resolve(request)
            val added = calls.edgeCount - priorEdges
            val end = System.nanoTime()
            println("ROUND ${calls.round} bodies=$bodies vertices=${export.vertexCount} edges=${export.edges.size} " +
                "transfers=${transfers.edges.size} receivers=${requests.size} targets=$added " +
                "solveNs=${resolved - start} dispatchNs=${end - resolved}")
            // The VF export depends on reachable bodies and site edges. A new
            // receiver of an existing target needs no extra round on its own.
            if (added == 0 && !pending.hasNext()) return Result(front, graph, answer)
            calls.round++
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        QilinSession.setUp(args.toList())
        val result = solve()
        PointsToSetsImport.inject(result.pta, result.graph, result.answer)
        println("EXPERIMENTAL PAR pairs=${result.answer.values.sumOf { it.size.toLong() }} " +
            "metrics=${PointsToSetsImport.qilinMetrics(result.pta)}")
    }
}
