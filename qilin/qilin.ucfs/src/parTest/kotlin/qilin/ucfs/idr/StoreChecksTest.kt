package qilin.ucfs.idr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import qilin.core.pag.AllocNode
import qilin.core.pag.LocalVarNode
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CutShortcutTest
import qilin.ucfs.graph.ImportedGraph
import soot.jimple.CastExpr

class StoreChecksTest {
    @Test
    fun onlyTheCastFeedingTheRejectedStoreLosesItsInput() {
        CutShortcutTest.setUp()
        val name = "qilin.ucfs.benchmark.csprogs.StoreChecks"
        val pta = QilinSession.runSpark(name)
        val pag = ImportedGraph.build(pta)
        val vf = IdrExport.build(pta, pag)
        val physical = IdrExport.build(pta, pag, IdrExport.Encoding.VFPB).edges
            .filter { it.src < vf.vertexCount && it.dst < vf.vertexCount }.toSet()
        val removed = (physical - vf.edges.toSet()).single()
        assertEquals(physical - removed, vf.edges.toSet())
        assertEquals("normal", removed.label)
        val target = pag.nodes[removed.dst] as LocalVarNode
        assertEquals("rejected", target.method.name)
        assertTrue(target.variable is CastExpr)
        val result = PartialCallPar().pointsTo(vf)
        fun returns(method: String) = result.flatMap { (v, objects) ->
            val node = pag.nodes[v]
            if (node !is LocalVarNode || node.method.declaringClass.name != name ||
                node.method.name != method || !node.toString().contains("Parm RETURN")) emptyList()
            else objects.map { (pag.nodes[it] as AllocNode).type.toString() }
        }.toSet()
        assertEquals(setOf("$name\$G"), returns("rejected"))
        assertEquals(setOf("$name\$H"), returns("mixed"))
        assertEquals(setOf("$name\$Child"), returns("child"))
        // The separate explicit checkcast remains outside the array-store rule.
        assertTrue("$name\$Child" in returns("cast"))
    }
}
