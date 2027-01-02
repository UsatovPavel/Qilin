package correctness.fields

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.refinement.fields.firstParentBeta
import org.cfl_idr_with_gll.refinement.fields.prepareFields
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private typealias ParentGraph = InputGraph<Int, TerminalInputLabel>

class ParentSupportTest {
    private val sources = setOf(0)
    private fun ParentGraph.arc(x: Int, label: String, y: Int) {
        addVertex(x)
        addVertex(y)
        addEdge(x, TerminalInputLabel(Term(label)), y)
    }

    private fun arcs(g: ParentGraph) = g.edges.flatMap { (u, edges) ->
        edges.map { Triple(u, it.label.toString(), it.targetVertex) }
    }.toSet()

    private fun compare(current: ParentGraph, old: ParentGraph = current) {
        val bounds = assertNotNull(prepareFields(old, sources).second)
        val actual = assertNotNull(firstParentBeta(current, sources, current.vertices, bounds))
        val oracle = QueryPhase(sources, current.vertices, false, CallBoundary.PARTIAL, null).parsePlain(current)
        assertEquals(oracle.paths, actual.paths)
        assertEquals(arcs(oracle.graph), arcs(actual.graph))
    }

    @Test
    fun survivingBracketsDoNotProveTheDeletedMiddle() {
        fun graph(middle: Boolean) = ParentGraph().apply {
            arc(0, "ob--f", 1)
            if (middle) arc(1, "normal", 2)
            arc(2, "cb--f", 3)
            arc(0, "normal", 4)
        }
        compare(graph(false), graph(true))
    }

    @Test
    fun bothAlternativesAndTheirNestedPhysicalEdgesSurvive() {
        val g = ParentGraph().apply {
            arc(0, "normal", 8)
            arc(0, "ob--f", 1)
            arc(1, "ob--g", 2)
            arc(2, "reset", 3)
            arc(2, "op--p", 3)
            arc(3, "cb--g", 4)
            arc(4, "cb--f", 8)
            arc(1, "pass", 4)
            arc(1, "put", 5)
            arc(5, "take", 4)
            arc(0, "put", 6)
            arc(6, "take", 7)
            arc(7, "ob--f", 1)
            arc(9, "ob--g", 2)
            arc(3, "cb--g", 10)
            arc(8, "put", 11)
        }
        compare(g)
    }

    @Test
    fun noCircularEvidenceOrSplicingOfUnrelatedParents() {
        val g = ParentGraph().apply {
            arc(0, "ob--a", 1)
            arc(1, "ob--a", 1)
            arc(2, "cb--a", 2)
            arc(2, "cb--a", 3)
            arc(0, "ob--b", 4)
            arc(4, "cb--b", 5)
            arc(4, "normal", 2)
            arc(0, "ob--c", 6)
            arc(6, "cb--c", 7)
            arc(4, "normal", 6)
        }
        compare(g)
    }

    @Test
    fun exhaustedProofAndIncomingSourceUseTheExistingParser() {
        val g = ParentGraph().apply {
            for (i in 0..4) {
                arc(i, "ob--$i", i + 1)
                arc(9 - i, "cb--$i", 10 - i)
            }
        }
        assertNull(prepareFields(g, sources).second)
        // The pre-alpha input also has neutral shortcuts. Losing these
        // changes the depth needed to prove the very same field matches.
        val old = ParentGraph().apply {
            for ((x, label, y) in arcs(g)) arc(x, label, y)
            for (i in 1..4) arc(i, "normal", 10 - i)
        }
        val shallow = assertNotNull(prepareFields(old, sources).second)
        assertNull(firstParentBeta(g, sources, g.vertices, shallow))
        val cycle = ParentGraph().apply {
            arc(0, "normal", 1)
            arc(1, "normal", 0)
        }
        val bounds = assertNotNull(prepareFields(cycle, sources).second)
        assertNull(firstParentBeta(cycle, sources, cycle.vertices, bounds))
    }
}
