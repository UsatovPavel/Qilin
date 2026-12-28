package qilin.ucfs.idr

import qilin.core.PTA
import qilin.core.pag.AllocNode
import qilin.core.pag.LocalVarNode
import qilin.ucfs.graph.CiEdge
import qilin.ucfs.graph.EdgeKind
import qilin.ucfs.graph.EdgeOrigin
import qilin.ucfs.graph.ImportedGraph
import soot.Local
import soot.RefType
import soot.SootClass
import soot.jimple.ArrayRef
import soot.jimple.AssignStmt
import soot.jimple.CastExpr
import soot.jimple.NewArrayExpr
import soot.jimple.NewExpr

/** Soot can insert a cast before an array store and reuse its destination for a later load.
 * Suppress only the impossible normal transfer into that cast, never the load or the store.
 */
internal object ImpossibleStore {
    private data class Candidate(
        val cast: Int, val value: Int, val array: Int, val allocation: NewExpr, val storage: NewArrayExpr
    )

    private fun resolved(type: RefType): SootClass? {
        if (!type.hasSootClass()) return null
        val c = type.sootClass
        return c.takeIf { it.isInScene && !it.isPhantom && it.resolvingLevel() >= SootClass.HIERARCHY &&
            it.type === type && !it.isInterface && !it.isAbstract }
    }

    private fun candidate(pta: PTA, pag: ImportedGraph, id: Int, node: LocalVarNode, cast: CastExpr): Candidate? {
        val method = node.method ?: return null
        if (!method.isDeclared || !method.declaringClass.isApplicationClass || !method.hasActiveBody()) return null
        val units = method.activeBody.units
        val assign = units.singleOrNull { it is AssignStmt && it.rightOp === cast } as? AssignStmt ?: return null
        val store = units.getSuccOf(assign) as? AssignStmt ?: return null
        if (assign.leftOp !is Local || store.rightOp !== assign.leftOp) return null
        val array = (store.leftOp as? ArrayRef)?.base as? Local ?: return null
        val value = cast.op as? Local ?: return null
        fun definition(local: Local) = (units.singleOrNull { stmt ->
            stmt.defBoxes.any { it.value === local }
        } as? AssignStmt)?.rightOp
        val allocation = definition(value) as? NewExpr ?: return null
        val storage = definition(array) as? NewArrayExpr ?: return null
        val component = storage.baseType as? RefType ?: return null
        if (cast.castType !== component) return null
        // Restrict the proof to distinct concrete siblings immediately below Object.
        val source = resolved(allocation.baseType) ?: return null
        val target = resolved(component) ?: return null
        if (source === target || source.name == target.name || !source.hasSuperclass() || !target.hasSuperclass()) return null
        val root = source.superclass
        if (root !== target.superclass || root.name != "java.lang.Object" || resolved(root.type) !== root) return null
        fun localId(local: Local): Int? {
            val n = pta.pag.findLocalVarNode(local) ?: return null
            return pag.idOf(n).takeIf { it >= 0 && n.method === method && n.variable === local }
        }
        return Candidate(id, localId(value) ?: return null, localId(array) ?: return null, allocation, storage)
    }

    fun blocked(pta: PTA, pag: ImportedGraph): Set<Int> {
        val candidates = mutableListOf<Candidate>()
        for ((id, node) in pag.nodes.withIndex()) {
            if (node !is LocalVarNode) continue
            val cast = node.variable as? CastExpr ?: continue
            candidate(pta, pag, id, node, cast)?.let(candidates::add)
        }
        if (candidates.isEmpty()) return emptySet()
        val inputs = HashMap<Int, MutableList<CiEdge>>()
        for (c in candidates) {
            for (id in listOf(c.cast, c.value, c.array)) inputs.getOrPut(id) { mutableListOf() }
        }
        for (edge in pag.edges) {
            if (edge.kind != EdgeKind.STORE) inputs[edge.dst]?.add(edge)
        }
        fun soleAllocation(id: Int, expr: Any): Boolean {
            val e = inputs.getValue(id).singleOrNull() ?: return false
            return e.kind == EdgeKind.ALLOC && e.origin == EdgeOrigin.INTRA &&
                (pag.nodes[e.src] as? AllocNode)?.newExpr === expr
        }
        return candidates.mapNotNullTo(mutableSetOf()) { c ->
            val edge = inputs.getValue(c.cast).singleOrNull()
            c.cast.takeIf { edge != null && edge.src == c.value && edge.kind == EdgeKind.ASSIGN &&
                edge.origin == EdgeOrigin.INTRA && soleAllocation(c.value, c.allocation) && soleAllocation(c.array, c.storage) }
        }
    }
}
