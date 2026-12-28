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
            val vf = IdrExport.build(pta, pag, IdrExport.Encoding.VF)
            val old = IdrExport.build(pta, pag, IdrExport.Encoding.VFPB)
            assertEquals(pag.nodes.size, vf.vertexCount)
            assertTrue(old.vertexCount > vf.vertexCount)
            assertFailsWith<IllegalArgumentException> { solver.pointsTo(old) }

            val graph = InputGraph<Int, TerminalInputLabel>()
            for (v in 0 until old.vertexCount) graph.addVertex(v)
            for ((from, to, label) in old.edges) graph.addEdge(from, TerminalInputLabel(Term(label)), to)
            fun vertices(kind: String) = old.extraKind.indices.filter { old.extraKind[it] == kind }
                .mapTo(HashSet()) { pag.nodes.size + it }
            val paths = getQueryMROverApproxStreaming(graph, vertices("src"), vertices("sink"))
            val expected = IdrRun.pointsTo(old, paths.mapTo(HashSet()) { it.source to it.target })
            assertTrue(expected.isNotEmpty(), program)
            val n = vf.vertexCount
            assertEquals(expected, (solver as PartialCallPar).solve(vf, n, vf.edges), program)

            val actual = solver.pointsTo(vf)
            for ((v, objs) in expected) assertTrue(actual[v].orEmpty().containsAll(objs), program)
            // Compare both grammars on the same expanded graph. Inverse calls introduce
            // new returning sites, so the original VFPB boundary labels are insufficient.
            val objects = pag.graph.allocIds().toSet()
            val variables = pag.graph.varIds().toSet()
            val expanded = FieldBases.expand(n, objects, vf.edges)
            val explicit = InputGraph<Int, TerminalInputLabel>()
            for (v in 0 until 3 * n) explicit.addVertex(v)
            fun edge(u: Int, label: String, v: Int) = explicit.addEdge(u, TerminalInputLabel(Term(label)), v)
            for ((u, v, label) in expanded) edge(u, label, v)
            val sites = expanded.map { it.label }.filter { it.startsWith("op--") }.toSet()
            val returns = expanded.map { it.label }.filter { it.startsWith("cp--") }.toSet()
            val shift = 2 * n
            for (o in objects) {
                edge(shift + o, "normal", o)
                for (site in returns) edge(shift + o, "op--" + site.drop(4), shift + o)
            }
            for (v in variables) {
                edge(v, "normal", shift + v)
                for (site in sites) edge(shift + v, "cp--" + site.drop(4), shift + v)
            }
            val answers = getQueryMROverApproxStreaming(explicit,
                objects.mapTo(HashSet()) { it + shift }, variables.mapTo(HashSet()) { it + shift })
            val byVariable = answers.groupBy({ it.target - shift }, { it.source - shift })
            assertEquals(byVariable.mapValues { it.value.toSet() }, actual, program)
        }
    }
}
