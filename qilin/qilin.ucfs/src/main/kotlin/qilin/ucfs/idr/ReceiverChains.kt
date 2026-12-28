package qilin.ucfs.idr

import qilin.core.PTA
import qilin.core.pag.AllocNode
import qilin.core.pag.LocalVarNode
import qilin.ucfs.graph.EdgeKind
import qilin.ucfs.graph.EdgeOrigin
import qilin.ucfs.idr.IdrExport.IdrEdge
import qilin.util.PTAUtils
import soot.Kind
import soot.SootMethod
import soot.jimple.AssignStmt
import soot.jimple.NewExpr

/** Prove a unique route from a concrete new to a receiver in the full Spark scene. */
internal class ReceiverChains(pta: PTA, private val vf: IdrExport) {
    private val pag = vf.pag
    private val input = arrayOfNulls<IdrEdge>(pag.nodes.size)
    private val blocked = BooleanArray(input.size)
    private val cache = HashMap<Int, List<Int>?>()
    private val calls = HashSet<Triple<Int, SootMethod, SootMethod>>()

    init {
        require(vf.encoding == IdrExport.Encoding.VF)
        for (e in vf.edges) {
            if (e.label.startsWith("ob--")) continue // a store does not define its base
            if (input[e.dst] != null) blocked[e.dst] = true
            input[e.dst] = e
        }
        // Check the imported constraints as well, including origins lost by VF deduplication.
        for (e in pag.edges) {
            if (e.kind == EdgeKind.STORE) continue
            val v = input[e.dst]
            if (v == null || v.src != e.src || when (e.origin) {
                    EdgeOrigin.INTRA -> v.label != "normal"
                    EdgeOrigin.CALL_ARG, EdgeOrigin.RECV_THIS -> !v.label.startsWith("op--")
                    else -> true
                }) blocked[e.dst] = true
        }
        val sites = vf.siteStmts.withIndex().associate { it.value to it.index }
        for (e in pta.callGraph) {
            val site = sites[e.srcStmt()] ?: continue
            when (e.kind()) {
                Kind.VIRTUAL, Kind.INTERFACE, Kind.SPECIAL, Kind.STATIC ->
                    calls.add(Triple(site, e.src(), e.tgt()))
            }
        }
    }

    private fun synchronous(m: SootMethod): Boolean {
        if (m.isPhantom) return false
        if (m.signature == "<java.security.AccessController: java.lang.Object doPrivileged(java.security.PrivilegedAction)>")
            return true // Qilin models this native as a synchronous run()
        return m.isConcrete && !m.isNative
    }

    private val values = HashMap<Int, Boolean>()
    private val definitions by lazy {
        vf.edges.asSequence().filterNot { it.label.startsWith("ob--") }.groupBy { it.dst }
    }

    // Receiver history alone is insufficient. A caught value may still carry an
    // unmatched call into the throwing method via FakeMain.globalThrow.
    fun valueHasOnlyLocalCopiesAndCalls(value: Int): Boolean =
        values.getOrPut(value) { checkValue(value) }

    private fun checkValue(value: Int): Boolean {
        val work = ArrayDeque<Int>()
        val seen = HashSet<Int>()
        var foundAllocation = false
        work.add(value)
        while (work.isNotEmpty()) {
            val v = work.removeLast()
            if (!seen.add(v)) continue
            val dest = (pag.nodes[v] as? LocalVarNode)?.method ?: return false
            if (!synchronous(dest)) return false
            for (e in definitions[v] ?: return false) {
                val n = pag.nodes[e.src]
                if (n is AllocNode) {
                    if (n.method != dest || n.newExpr !is NewExpr || e.label != "normal") return false
                    foundAllocation = true
                    continue
                }
                val src = (n as? LocalVarNode)?.method ?: return false
                if (e.label == "normal") {
                    if (src != dest) return false
                } else {
                    if (!e.label.startsWith("op--")) return false
                    if (Triple(e.label.substringAfter("--").toInt(), src, dest) !in calls) return false
                }
                work.add(e.src)
            }
        }
        return foundAllocation
    }

    fun path(base: Int, obj: Int): List<Int>? {
        // Called only for a singleton Spark set at base.
        if (base !in cache) cache[base] = trace(base, obj)
        return cache[base]
    }

    private fun trace(base: Int, obj: Int): List<Int>? {
        val alloc = pag.nodes[obj] as? AllocNode ?: return null
        val expr = alloc.newExpr as? NewExpr ?: return null
        val origin = alloc.method ?: return null
        if (!origin.isConcrete || !origin.declaringClass.isApplicationClass) return null
        if (PTAUtils.getMethodBody(origin).units.count { it is AssignStmt && it.rightOp === expr } != 1) return null
        val stack = ArrayList<Int>()
        val seen = HashSet<Int>()
        var v = base
        while (v != obj) {
            if (!seen.add(v) || blocked[v]) return null
            val e = input[v] ?: return null
            val dest = (pag.nodes[v] as? LocalVarNode)?.method ?: return null
            val src = if (e.src == obj) origin else (pag.nodes[e.src] as? LocalVarNode)?.method ?: return null
            if (!synchronous(dest) || !synchronous(src)) return null
            if (e.label == "normal") {
                if (src != dest) return null
            } else {
                if (!e.label.startsWith("op--") || e.src == obj) return null
                val id = e.label.substringAfter("--").toInt()
                if (Triple(id, src, dest) !in calls) return null
                stack.add(id)
            }
            v = e.src
        }
        return stack.reversed()
    }
}
