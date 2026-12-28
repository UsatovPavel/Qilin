package qilin.ucfs.idr

import java.util.IdentityHashMap
import qilin.core.pag.LocalVarNode
import qilin.core.pag.Node
import qilin.ucfs.graph.CiEdge
import qilin.ucfs.graph.EdgeKind
import qilin.ucfs.graph.EdgeOrigin
import soot.Local
import soot.Modifier
import soot.RefType
import soot.SootClass
import soot.SootMethod
import soot.jimple.AssignStmt
import soot.jimple.IdentityStmt
import soot.jimple.NewExpr
import soot.jimple.ReturnStmt
import soot.jimple.ThisRef
import soot.jimple.VirtualInvokeExpr

/** Certificates for application locals in the same loaded, single-scene model as the PAG.
 * Every Jimple definition must be understood and the incoming value edges must agree.
 * A field store uses its destination as a base, so it does not define that local.
 */
internal class DefinitionTypes {
    private val returns = IdentityHashMap<SootMethod, Boolean>()

    fun bounds(nodes: List<Node>, edges: List<CiEdge>, queries: Set<Int>): Map<Int, Set<SootClass>> {
        if (edges.isEmpty()) return emptyMap()
        val byMethod = HashMap<SootMethod, IdentityHashMap<Local, Int>>()
        for (id in queries) {
            val node = nodes[id] as? LocalVarNode ?: continue
            val local = node.variable as? Local ?: continue
            val m = node.method ?: continue
            if (m.declaringClass.isApplicationClass && m.hasActiveBody() && !m.isNative && !m.isPhantom)
                byMethod.getOrPut(m) { IdentityHashMap() }[local] = id
        }
        val candidates = HashMap<Int, Sources>()
        for ((m, ids) in byMethod) {
            for (stmt in m.activeBody.units) for (box in stmt.defBoxes) {
                val local = box.value as? Local ?: continue
                val id = ids[local] ?: continue
                val sources = candidates.getOrPut(id) { Sources() }
                val rhs = (stmt as? AssignStmt)?.takeIf { it.leftOp === local }?.rightOp
                when (rhs) {
                    is NewExpr -> {
                        val cls = (rhs.type as? RefType)?.knownClass()
                        if (cls == null) sources.valid = false else sources.allocations.add(cls)
                    }
                    is VirtualInvokeExpr -> {
                        val target = selfCall(rhs)
                        if (target == null) sources.valid = false else sources.calls.add(target)
                    }
                    else -> sources.valid = false
                }
            }
        }
        val proven = HashMap<Int, MutableSet<SootClass>>()
        for (edge in edges) {
            if (edge.kind == EdgeKind.STORE) continue
            val sources = candidates[edge.dst] ?: continue
            if (!sources.valid) continue
            val from = nodes[edge.src]
            val cls = when {
                edge.kind == EdgeKind.ALLOC && edge.origin == EdgeOrigin.INTRA -> {
                    val type = ReceiverTypes.exactType(from) as? RefType
                    type?.knownClass()?.takeIf { sources.allocations.remove(it) }
                }
                edge.kind == EdgeKind.ASSIGN && edge.origin == EdgeOrigin.CALL_RET &&
                    from is LocalVarNode && from.isReturn && sources.calls.remove(from.method) ->
                    from.method.declaringClass
                else -> null
            }
            if (cls == null) sources.valid = false
            else proven.getOrPut(edge.dst) { HashSet() }.add(cls)
        }
        return proven.filterKeys { candidates.getValue(it).complete() }
    }

    private class Sources {
        var valid = true
        val allocations = HashSet<SootClass>()
        val calls = HashSet<SootMethod>()
        fun complete() = valid && allocations.isEmpty() && calls.isEmpty()
    }

    private fun RefType.knownClass(): SootClass? {
        if (!hasSootClass()) return null
        return sootClass.takeIf { ReceiverTypes.resolved(it) && !it.isInterface && !it.isAbstract }
    }

    // Only a final receiver with the exact implementation available. Normal returns must
    // use the unchanged receiver, possibly via one other verified fluent method.
    private fun selfCall(call: VirtualInvokeExpr, forward: Boolean = true): SootMethod? {
        val ref = call.methodRef
        val owner = ref.declaringClass
        if (!ReceiverTypes.resolved(owner) || owner.modifiers and Modifier.FINAL == 0 ||
            owner.isInterface || owner.isAbstract || owner.resolvingLevel() < SootClass.SIGNATURES) return null
        val target = owner.getMethodUnsafe(ref.subSignature) ?: return null
        if (target.isStatic || target.isNative || target.isPhantom || !target.hasActiveBody() ||
            target.returnType !== owner.type || target.declaringClass !== owner) return null
        val ok = if (forward) returns.getOrPut(target) { returnsThis(target, true) }
                 else returnsThis(target, false)
        return target.takeIf { ok }
    }

    private fun returnsThis(method: SootMethod, forward: Boolean): Boolean {
        val units = method.activeBody.units
        val entry = units.firstOrNull() as? IdentityStmt ?: return false
        if (entry.rightOp !is ThisRef) return false
        val self = entry.leftOp as? Local ?: return false
        // Jimple can reuse the receiver slot for the result of a fluent call.
        // Every write to that slot must itself preserve the initial receiver.
        fun forwards(stmt: soot.Unit): Boolean {
            if (!forward) return false
            val call = (stmt as? AssignStmt)?.rightOp as? VirtualInvokeExpr ?: return false
            return call.base === self && selfCall(call, false)?.declaringClass === method.declaringClass
        }
        for (u in units) {
            if (u !== entry && u.defBoxes.any { it.value === self } && !forwards(u)) return false
        }
        var sawReturn = false
        for (stmt in units) {
            if (stmt !is ReturnStmt) continue
            sawReturn = true
            val value = stmt.op as? Local ?: return false
            if (value === self) continue
            if (!forward) return false
            val def = units.singleOrNull { it.defBoxes.any { box -> box.value === value } } as? AssignStmt
                ?: return false
            if (!forwards(def)) return false
        }
        return sawReturn
    }
}
