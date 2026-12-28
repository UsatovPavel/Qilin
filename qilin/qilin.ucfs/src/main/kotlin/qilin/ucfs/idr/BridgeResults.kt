package qilin.ucfs.idr

import qilin.core.pag.LocalVarNode
import qilin.ucfs.graph.EdgeKind
import qilin.ucfs.graph.EdgeOrigin
import qilin.ucfs.graph.ImportedGraph
import soot.Local
import soot.SootClass
import soot.SootMethod
import soot.jimple.AssignStmt
import soot.jimple.CastExpr
import soot.jimple.IdentityStmt
import soot.jimple.ParameterRef
import soot.jimple.ReturnStmt
import soot.jimple.ThisRef
import soot.jimple.VirtualInvokeExpr

/** Successful values of the single checkcast in a javac compareTo bridge. */
internal object BridgeResults {
    private const val BRIDGE_AND_SYNTHETIC = 0x0040 or 0x1000

    fun bounds(pag: ImportedGraph): Map<Int, SootClass> {
        val expected = HashMap<Int, Any>()
        for ((id, node) in pag.nodes.withIndex()) {
            if (node !is LocalVarNode || node.variable !is CastExpr) continue
            val cast = node.variable as CastExpr
            if (bridgeCopy(node.method, cast) != null) expected[id] = cast.op
        }
        if (expected.isEmpty()) return emptyMap()

        // Verify the expression and the assigned local independently. An extra
        // definition of the local must not constrain the other incoming value.
        for (edge in pag.edges) {
            if (edge.src !in expected || edge.kind != EdgeKind.ASSIGN) continue
            val source = pag.nodes[edge.src] as LocalVarNode
            val cast = source.variable as? CastExpr ?: continue
            val dest = pag.nodes[edge.dst] as? LocalVarNode ?: continue
            if (source.method === dest.method && dest.variable === bridgeCopy(source.method, cast)) {
                expected[edge.dst] = cast
            }
        }
        val result = HashMap<Int, SootClass>()
        for (edge in pag.edges) {
            if (edge.kind == EdgeKind.STORE) continue
            val value = expected[edge.dst] ?: continue
            val dest = pag.nodes[edge.dst] as LocalVarNode
            val src = pag.nodes[edge.src] as? LocalVarNode
            if (edge.kind == EdgeKind.ASSIGN && edge.origin == EdgeOrigin.INTRA &&
                src?.method === dest.method && src?.variable === value && edge.dst !in result) {
                result[edge.dst] = dest.method.declaringClass
            } else {
                expected.remove(edge.dst)
                result.remove(edge.dst)
            }
        }
        return result
    }

    private fun bridgeCopy(method: SootMethod, cast: CastExpr): Local? {
        if (method.modifiers and BRIDGE_AND_SYNTHETIC != BRIDGE_AND_SYNTHETIC ||
            method.isStatic || !method.isDeclared || !method.hasActiveBody() ||
            method.subSignature != "int compareTo(java.lang.Object)") return null
        val owner = method.declaringClass
        val body = method.activeBody
        if (cast.castType !== owner.type || body.traps.isNotEmpty() || body.units.size != 5) return null
        val units = body.units.toList()
        val receiver = units[0] as? IdentityStmt ?: return null
        val parameter = units[1] as? IdentityStmt ?: return null
        val check = units[2] as? AssignStmt ?: return null
        val invoke = units[3] as? AssignStmt ?: return null
        val ret = units[4] as? ReturnStmt ?: return null
        val call = invoke.rightOp as? VirtualInvokeExpr ?: return null
        val copy = check.leftOp as? Local ?: return null
        if (receiver.rightOp !is ThisRef || (parameter.rightOp as? ParameterRef)?.index != 0 ||
            check.rightOp !== cast || cast.op !== parameter.leftOp ||
            setOf(receiver.leftOp, parameter.leftOp, copy, invoke.leftOp).size != 4 ||
            call.base !== receiver.leftOp || call.argCount != 1 || call.getArg(0) !== copy ||
            call.methodRef.declaringClass !== owner ||
            call.methodRef.subSignature.toString() != "int compareTo(${owner.name})" ||
            ret.op !== invoke.leftOp) return null
        return copy
    }
}
