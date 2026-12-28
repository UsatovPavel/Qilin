package qilin.ucfs.idr

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import qilin.core.pag.AllocNode
import qilin.core.pag.LocalVarNode
import qilin.core.pag.MergedNewExpr
import qilin.ucfs.QilinSession
import qilin.ucfs.graph.CiEdge
import qilin.ucfs.graph.EdgeKind
import qilin.ucfs.graph.EdgeOrigin
import qilin.ucfs.graph.ImportedGraph
import soot.Local
import soot.SootClass
import soot.jimple.AssignStmt
import soot.jimple.VirtualInvokeExpr

class DefinitionTypesTest {
    @Test
    fun keepsEveryPossibleSourceAndRejectsOnlyCertifiedIncompatibleClasses() {
        val root = File("..").canonicalFile
        val program = "qilin.fixture.Definitions"
        QilinSession.setUp(listOf(
            "-apppath", File(root, "qilin.ucfs/build/classes/java/test").path,
            "-mainclass", program, "-se", "-jre=" + File(root, "artifact/benchmarks/JREs/jre1.6.0_45").path,
            "-clinit=ONFLY"
        ))
        val pag = ImportedGraph.build(QilinSession.runSpark(program))
        val nodes = pag.nodes.toMutableList()
        fun allocation(name: String) = nodes.filterIsInstance<AllocNode>().first { it.type.toString() == program + "$" + name }
        val parent = allocation("Parent")
        val child = allocation("Child")
        val extra = allocation("Extra")
        val good = nodes.indexOf(child)
        val bad = nodes.indexOf(extra)
        fun local(method: String, call: Boolean): Int = nodes.indexOfFirst { n ->
            n is LocalVarNode && n.variable is Local && n.method.name == method &&
                n.method.activeBody.units.any { stmt ->
                    stmt is AssignStmt && stmt.leftOp === n.variable &&
                        (if (call) stmt.rightOp is VirtualInvokeExpr else stmt.rightOp is soot.jimple.NewExpr)
                }
        }.also { assertTrue(it >= 0, method) }
        val j = soot.jimple.Jimple.v()
        // Soot can put new expressions in separate temporaries. Explicitly model a join
        // where the same local receives both allocation expressions.
        val either = (nodes[local("either", false)] as LocalVarNode).method
        val joined = j.newLocal("joined", soot.RefType.v("java.lang.Object"))
        either.activeBody.locals.add(joined)
        for (obj in listOf(parent, extra)) {
            either.activeBody.units.add(j.newAssignStmt(joined, obj.newExpr as soot.jimple.NewExpr))
        }
        val pick = nodes.size
        nodes.add(LocalVarNode(joined, joined.type, either))
        val edges = pag.edges + listOf(parent, extra).map {
            CiEdge(EdgeKind.ALLOC, nodes.indexOf(it), pick, -1, EdgeOrigin.INTRA)
        }
        val fluent = local("fluent", true)
        val unknown = local("unknown", true)
        val bridge = local("covariant", true)
        val synthetic = nodes.size
        nodes.add(AllocNode("unmodeled", extra.type, null))
        val mixed = nodes.size
        nodes.add(AllocNode(MergedNewExpr.v(child.type as soot.RefType), extra.type, null))
        val unrelated = nodes.size
        val literal = soot.jimple.StringConstant.v("unrelated")
        nodes.add(AllocNode(literal, literal.type, null))
        val objects = setOf(nodes.indexOf(parent), good, bad, synthetic, mixed, unrelated)
        val raw = listOf(pick, fluent, unknown, bridge).associateWith { objects }
        val result = ReceiverTypes.filterNodes(nodes, raw, edges)
        assertEquals(objects - unrelated, result[pick])
        assertEquals(objects, result[unknown])
        assertEquals(objects, result[bridge])
        assertEquals(setOf(good, synthetic, mixed), result[fluent])
        val extraFlow = CiEdge(EdgeKind.ALLOC, bad, fluent, -1, EdgeOrigin.INTRA)
        assertEquals(objects, ReceiverTypes.filterNodes(nodes, raw, edges + extraFlow)[fluent])
        assertEquals(raw, ReceiverTypes.filterNodes(nodes, raw, emptyList()))
        assertTrue(raw.values.all { it === objects })

        // Soot interns names. A shadow class can detach the canonical definition.
        // Only create it after the ordinary, unambiguous case.
        val shadow = SootClass(program + "$" + "Extra")
        val detached = nodes.size
        nodes.add(AllocNode(soot.jimple.Jimple.v().newNewExpr(shadow.type), shadow.type, null))
        assertEquals(setOf(good, bad, synthetic, mixed, detached),
            ReceiverTypes.filterNodes(nodes, mapOf(fluent to (objects + detached)), pag.edges)[fluent])
        val node = nodes[fluent] as LocalVarNode
        val body = node.method.activeBody
        val v = node.variable as Local
        body.units.add(soot.jimple.Jimple.v().newAssignStmt(v, v))
        assertEquals(objects, ReceiverTypes.filterNodes(nodes, raw, edges)[fluent])
    }
}
