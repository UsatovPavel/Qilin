package correctness.fields

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.QuerySummary
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.refinement.ColumnHistory
import org.cfl_idr_with_gll.refinement.QueryPaths
import org.cfl_idr_with_gll.refinement.fields.lostOnlyFieldLeaf
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private typealias LeafGraph = InputGraph<Int, TerminalInputLabel>

class FieldLeafTest {
    private val sources = setOf(0, 3)

    private fun LeafGraph.arc(u: Int, label: String, v: Int) {
        addVertex(u)
        addVertex(v)
        addEdge(u, TerminalInputLabel(Term(label)), v)
    }

    private fun lostOnlyFieldLeaf(alpha: QuerySummary, beta: LeafGraph, starts: Set<Int>): Boolean {
        fun size(g: LeafGraph) = g.edges.values.sumOf { it.size.toLong() }
        return lostOnlyFieldLeaf(alpha, beta, starts, size(alpha.graph) - size(beta))
    }

    private fun core() = LeafGraph().apply {
        arc(0, "normal", 1)
        arc(3, "normal", 1)
        arc(1, "reset", 4)
    }

    private fun cycle(label: String = "ob--f") = core().apply {
        arc(1, "cb--f", 2)
        arc(2, label, 1)
    }

    private fun phase(g: LeafGraph, calls: Boolean) =
        QueryPhase(sources, g.vertices, calls, CallBoundary.PARTIAL, null).parsePlain(g)

    @Test
    fun isolatedExcursionPreservesEveryOtherWitnessAndAnswer() {
        val alpha = phase(cycle(), true)
        val beta = phase(alpha.graph, false)
        assertTrue(2 in alpha.graph.vertices && 2 !in beta.graph.vertices)
        assertTrue(lostOnlyFieldLeaf(alpha, beta.graph, sources))
        val next = phase(beta.graph, true)
        assertEquals(alpha.paths, next.paths)
        assertEquals(beta.graph.edges, next.graph.edges)
        assertEquals(beta.paths, phase(next.graph, false).paths)
    }

    @Test
    fun successfulEndAfterOddFieldPrefixMustNotDisappear() {
        val g = cycle().apply { arc(0, "ob--f", 1) }
        val alpha = phase(g, true)
        assertTrue(Path(0, 2) in alpha.paths)
        assertFalse(lostOnlyFieldLeaf(alpha, core(), sources))
    }

    @Test
    fun restoredCopiesAreRealEnds() {
        val history = ColumnHistory(8)
        history.addGroup(0, listOf(4, 2))
        val paths = history.build(mapOf(0 to listOf(3)))
        assertFalse(lostOnlyFieldLeaf(QuerySummary(paths, cycle()), core(), sources))
    }

    @Test
    fun rejectOtherLabelsSourcesAndAdditionalLosses() {
        fun recognized(g: LeafGraph, starts: Set<Int> = sources): Boolean {
            val paths = QueryPaths.Builder().apply { add(0, 1) }.build()
            return lostOnlyFieldLeaf(QuerySummary(paths, g), core(), starts)
        }
        assertFalse(recognized(cycle("ob--g")))
        assertFalse(recognized(cycle("cb--f")))
        assertFalse(recognized(cycle(), sources + 1))
        assertFalse(recognized(cycle(), sources + 2))
        assertFalse(recognized(cycle().apply { arc(2, "normal", 4) }))
        assertFalse(recognized(cycle().apply { arc(1, "normal", 2) }))
        assertFalse(recognized(cycle().apply { arc(1, "normal", 4) }))
    }
}
