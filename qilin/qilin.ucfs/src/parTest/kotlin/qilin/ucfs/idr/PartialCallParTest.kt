package qilin.ucfs.idr

import org.cfl_idr_with_gll.getQueryMROverApproxStreaming
import org.cfl_idr_with_gll.models.Path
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
    fun invalidRoleAfterAValidPairLeavesThePreviousDumpAlone() {
        CorePagTest.setUp()
        val pta = QilinSession.runSpark(CorePagTest.FS1)
        val pag = ImportedGraph.build(pta)
        val vf = IdrExport.build(pta, pag)
        val obj = pag.graph.allocIds().first()
        val variable = pag.graph.varIds().first()
        val facts = PartialCallPar().facts(vf, linkedSetOf(Path(obj, variable), Path(variable, obj)))
        val file = kotlin.io.path.createTempFile().toFile()
        try {
            file.writeText("previous")
            assertFailsWith<IllegalStateException> { ReceiverTypes.collectAndDump(pag.nodes, facts, file) }
            assertEquals("previous", file.readText())
            val valid = PartialCallPar().facts(vf, setOf(Path(obj, variable)))
            ReceiverTypes.collectAndDump(pag.nodes, valid, file)
            assertEquals("$variable\t$obj\n", file.readText())
            assertFailsWith<IllegalStateException> { ReceiverTypes.collectAndDump(pag.nodes, facts, null) }
        } finally {
            file.delete()
        }
    }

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
            assertFailsWith<IllegalArgumentException> { solver.finalFacts(old) }

            val graph = InputGraph<Int, TerminalInputLabel>()
            for (v in 0 until old.vertexCount) graph.addVertex(v)
            for ((from, to, label) in old.edges) graph.addEdge(from, TerminalInputLabel(Term(label)), to)
            fun vertices(kind: String) = old.extraKind.indices.filter { old.extraKind[it] == kind }
                .mapTo(HashSet()) { pag.nodes.size + it }
            val paths = getQueryMROverApproxStreaming(graph, vertices("src"), vertices("sink"))
            val expected = IdrRun.pointsTo(old, paths.mapTo(HashSet()) { it.source to it.target })
            assertTrue(expected.isNotEmpty(), program)
            assertEquals(expected, solver.pointsTo(vf), program)
            val facts = solver.finalFacts(vf)
            val seen = HashSet<Pair<Int, Int>>()
            facts.forEach { id, obj ->
                assertTrue(seen.add(id to obj))
                assertEquals(null, vf.pointsToFact(id, obj))
            }
            assertEquals(expected.flatMap { (v, os) -> os.map { v to it } }.toSet(), seen)
            val collected = ReceiverTypes.collect(pag.nodes, facts, null)
            assertEquals(seen.size.toLong(), collected.rawPairs)
            assertEquals(ReceiverTypes.filter(pag, expected), collected.pointsTo)
            val other = object : ParSolver {
                override fun pointsTo(export: IdrExport) = expected
            }
            assertEquals(collected, ReceiverTypes.collect(pag.nodes, other.finalFacts(vf), null))
        }
    }
}
