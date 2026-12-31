package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.fieldBasis
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import java.util.BitSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private typealias BasisGraph = InputGraph<Int, TerminalInputLabel>

class FieldBasisTest {
    private fun bits(vararg ids: Int) = BitSet().apply { ids.forEach { set(it) } }

    @Test
    fun twoDisjointColumnsAlreadyCoverTheThird() {
        val a = bits(0)
        val b = bits(1)
        val ab = bits(0, 1)
        val cover = fieldBasis(setOf(ab, b, a))
        assertEquals(setOf(a, b), cover.getValue(ab).toSet())
        assertEquals(listOf(a), cover.getValue(a))
        assertEquals(listOf(b), cover.getValue(b))
    }

    @Test
    fun overlapDoesNotAddObjectsAndPartialUnionsDoNotReplaceColumns() {
        val ab = bits(0, 64)
        val bc = bits(64, 130)
        val ac = bits(0, 130)
        val abc = bits(0, 64, 130)
        val abd = bits(0, 64, 131)
        val cover = fieldBasis(setOf(abc, abd, ab, bc, ac))
        for (root in listOf(ab, bc, ac, abd)) assertEquals(listOf(root), cover.getValue(root))
        assertEquals(2, cover.getValue(abc).size)
        for ((key, parts) in cover) {
            assertEquals(key, BitSet().apply { parts.forEach { or(it) } })
        }
    }

    @Test
    fun bothPhysicalWaysToTheSameAnswerSurviveAChangeOfSources() {
        val starts = setOf(0, 1, 2)
        val targets = setOf(20)
        val beta = QueryPhase(starts, targets, false, CallBoundary.PARTIAL, null)
        for (extra in listOf(true, false, true)) {
            val g = BasisGraph()
            for (v in 0..20) g.addVertex(v)
            fun edge(u: Int, v: Int, label: String) = g.addEdge(u, TerminalInputLabel(Term(label)), v)
            for ((id, from) in listOf(listOf(0, 1), listOf(1, 2), if (extra) listOf(0, 1, 2) else listOf(1)).withIndex()) {
                for (u in from) edge(u, 5 + id, "normal")
                edge(5 + id, 10 + id, "ob--f$id")
                edge(10 + id, 20, "cb--f$id")
            }
            val ref = QueryPhase(starts, targets, false, CallBoundary.PARTIAL, null).parsePlain(g)
            val actual = beta.parse(g)
            assertEquals(3, actual.paths.size)
            assertEquals(ref.paths, actual.paths)
            fun arcs(graph: BasisGraph) = graph.edges.flatMap { (u, es) ->
                es.map { Triple(u, it.label.terminal, it.targetVertex) }
            }.toSet()
            assertTrue(arcs(g).isNotEmpty())
            assertEquals(arcs(g), arcs(ref.graph))
            assertEquals(arcs(ref.graph), arcs(actual.graph))
        }
    }
}
