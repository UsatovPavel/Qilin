package qilin.ucfs.idr

import org.cfl_idr_with_gll.getQueryMROverApproxStreaming
import org.junit.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CorePagTest
import qilin.ucfs.benchmark.IdrExportTest
import qilin.ucfs.graph.ImportedGraph
import java.util.ServiceLoader
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PartialCallParTest {
    @Test
    fun originalObjectsAndVariablesGiveTheSameAnswersAsExplicitBoundaries() {
        CorePagTest.setUp()
        val solver = ServiceLoader.load(ParSolver::class.java).single()
        for (program in IdrExportTest.PROGRAMS) {
            val pta = QilinSession.runSpark(program)
            val pag = ImportedGraph.build(pta)
            val direct = IdrExport.build(pta, pag, IdrExport.Encoding.DIRECT)
            val explicit = IdrExport.build(pta, pag, IdrExport.Encoding.EXPLICIT_BOUNDARIES)
            assertEquals(pag.nodes.size, direct.vertexCount)
            assertTrue(explicit.vertexCount > direct.vertexCount)
            assertFailsWith<IllegalArgumentException> { solver.pointsTo(explicit) }

            val graph = InputGraph<Int, TerminalInputLabel>()
            for (v in 0 until explicit.vertexCount) graph.addVertex(v)
            for ((from, to, label) in explicit.edges) graph.addEdge(from, TerminalInputLabel(Term(label)), to)
            fun vertices(kind: String) = explicit.extraKind.indices.filter { explicit.extraKind[it] == kind }
                .mapTo(HashSet()) { pag.nodes.size + it }
            val paths = getQueryMROverApproxStreaming(graph, vertices("src"), vertices("sink"))
            val expected = IdrRun.pointsTo(explicit, paths.mapTo(HashSet()) { it.source to it.target })
            assertTrue(expected.isNotEmpty(), program)
            assertEquals(expected, solver.pointsTo(direct), program)
        }
    }
}
