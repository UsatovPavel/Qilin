package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.fieldPredecessors
import org.cfl_idr_with_gll.grammar.dyckAlphaGrammarKParity
import org.cfl_idr_with_gll.oddCandidates
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.grammar.combinator.regexp.Nt
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private typealias OddGraph = InputGraph<Int, TerminalInputLabel>

class OddCallTest {
    private fun OddGraph.arc(a: Int, label: String, b: Int) {
        addVertex(a)
        addVertex(b)
        addEdge(a, TerminalInputLabel(Term(label)), b)
    }

    @Test
    fun onlyPartialSingleBitGrammarExposesTheOddEntry() {
        for (boundary in CallBoundary.entries) for (k in 1..2) {
            var rule: Nt? = null
            val grammar = dyckAlphaGrammarKParity(
                DefaultTerminalFormat, listOf("c"), listOf("f", "g"), k, boundary
            ) { rule = it }
            grammar.rsm
            if (boundary == CallBoundary.PARTIAL && k == 1) {
                assertFalse(assertNotNull(rule).nonterm.startState.isFinal)
            } else { assertNull(rule) }
        }
    }

    @Test
    fun enterMatchedCallsAndSkipClosedCallsWithoutCrossingFreeReturns() {
        val g = OddGraph().apply {
            arc(-7, "op--recursive", 1)
            arc(1, "op--recursive", 1)
            arc(1, "normal", 2)
            arc(2, "ob--f", 3)
            arc(3, "cp--recursive", 4)
            arc(4, "cb--g", 5)
            arc(6, "op--done", 7)
            arc(7, "cp--done", 4)
            arc(8, "op--free", 2)
            arc(9, "op--done", 10)
            arc(11, "reset", 2)
        }
        assertEquals<Set<Int>?>(setOf(-7, 1, 2, 3, 4, 6, 7, 8, 11), fieldPredecessors(g, false))
        assertEquals<Set<Int>?>(setOf(-7, 1, 2, 4, 6, 9, 11), fieldPredecessors(g, true))
        assertNull(oddCandidates(CallLoopInputGraph()))
    }

    @Test
    fun removingTheLastReturnAndSplittingRepresentativesPreservesAnswersAndSupport() {
        val sources = setOf(0, 1)
        val targets = (2..12).toSet()
        val session = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        for (first in 2..6) {
            val g = OddGraph().apply {
                (sources + targets).forEach(::addVertex)
                for (i in first..5) {
                    arc(0, "normal", i)
                    arc(i, "op--1", 6)
                }
                arc(1, "op--1", 6)
                arc(6, "op--1", 6)
                arc(6, "ob--f", 7)
                if (first < 5) arc(7, "cp--1", 8)
                arc(8, "cb--g", 9)
                arc(7, "reset", 8)
                arc(9, "normal", 10)
                arc(11, "cb--f", 12)
                arc(12, "ob--g", 11)
            }
            compare(session, g, sources, targets)
        }
    }

    @Test
    fun noCallsResetAndEmptyOddRelation() {
        val sources = setOf(0)
        val targets = (1..4).toSet()
        for (field in listOf(true, false)) {
            val g = OddGraph().apply {
                (sources + targets).forEach(::addVertex)
                arc(0, "normal", 1)
                arc(1, if (field) "ob--f" else "normal", 2)
                arc(2, "reset", 3)
                arc(3, if (field) "cb--f" else "normal", 4)
            }
            compare(QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null), g, sources, targets)
        }
    }

    private fun compare(session: QueryPhase, g: OddGraph, sources: Set<Int>, targets: Set<Int>) {
        fun support(graph: OddGraph) = buildSet {
            for (v in graph.vertices) for (e in graph.getEdges(v)) add(Triple(v, e.label, e.targetVertex))
        }
        val original = CallLoopInputGraph()
        g.vertices.forEach(original::addVertex)
        for ((from, label, to) in support(g)) original.addEdge(from, label, to)
        val expected = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null).parse(original)
        val result = session.parse(g)
        assertEquals(expected.paths, result.paths)
        assertEquals(expected.graph.vertices, result.graph.vertices)
        assertEquals(support(expected.graph), support(result.graph))
    }
}
