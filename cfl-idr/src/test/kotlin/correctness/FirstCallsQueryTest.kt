package correctness

import org.cfl_idr_with_gll.*
import org.cfl_idr_with_gll.grammar.PartialLabels
import org.cfl_idr_with_gll.graph.parseDyckComponent
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private typealias CallsGraph = InputGraph<Int, TerminalInputLabel>

class FirstCallsQueryTest {
    private val g = CallsGraph()
    private fun edge(x: Int, label: String, y: Int) {
        g.addVertex(x)
        g.addVertex(y)
        g.addEdge(x, TerminalInputLabel(Term(label)), y)
    }

    private fun check(starts: Set<Int>): Pair<Set<Pair<Int, Int>>, Set<Triple<Int, String, Int>>> {
        val (calls, fields, graph) = parseDyckComponent(g, DefaultTerminalFormat, CallBoundary.PARTIAL)
        starts.forEach(graph::addStartVertex)
        val pairs = mutableSetOf<Pair<Int, Int>>()
        val support = mutableSetOf<Triple<Int, String, Int>>()
        val expected = QueryPhase(starts, g.vertices, true, CallBoundary.PARTIAL, null).parsePlain(g)
        assertTrue(firstCalls(graph, calls, fields, PartialLabels(true, true),
            { u, v -> assertTrue(pairs.add(u to v)) },
            { u, c, v -> support.add(Triple(u, c.toString(), v)) }))
        assertEquals(expected.paths.map { it.source to it.target }.toSet(), pairs)
        assertEquals(expected.graph.edges.flatMap { (u, edges) ->
            edges.map { Triple(u, it.label.toString(), it.targetVertex) }
        }.toSet(), support)
        return pairs to support
    }

    private fun sharedTail() {
        edge(2, "op--9", 3)
        edge(3, "cp--9", 4)
        edge(4, "cp--10", 5)
    }

    @Test
    fun onlyOneCallerMayReturnAfterTheMatchedPair() {
        sharedTail()
        edge(0, "normal", 2)
        edge(1, "op--09", 2)
        val (pairs, _) = check(setOf(0, 1))
        assertTrue(0 to 5 in pairs)
        assertFalse(1 to 5 in pairs)
    }

    @Test
    fun matchingAnswersCanHideAnUnsupportedPrefix() {
        sharedTail()
        edge(0, "ob--f", 1)
        edge(1, "normal", 2)
        edge(1, "op--7", 2)
        edge(5, "cb--f", 6)
        val (pairs, support) = check(setOf(0))
        assertEquals(setOf(0 to 6), pairs)
        assertFalse(Triple(1, "op--7", 2) in support)
    }

    @Test
    fun resetPreservesParityAndTransfersRequireAnEvenPrefix() {
        edge(-1, "ob--f", 1)
        edge(1, "op--7", 2)
        edge(2, "reset", 3)
        edge(3, "cp--8", 4)
        edge(4, "pass", 5)
        edge(4, "put", 6)
        edge(6, "take", 7)
        edge(4, "cb--f", 8)
        edge(8, "put", 9)
        edge(9, "take", 10)
        edge(10, "op--11", 11)
        edge(11, "cp--11", 12)
        val (pairs, support) = check(setOf(-1))
        assertEquals(setOf(8, 10, 11, 12), pairs.map { it.second }.toSet())
        assertFalse(support.any { it.first == 4 && it.third in 5..6 })
    }

    @Test
    fun sharedArgumentsRecursionAndBothReturnsSurvive() {
        edge(0, "normal", 1)
        edge(0, "normal", 2)
        edge(1, "op--x", 3)
        edge(2, "op--x", 3)
        edge(3, "op--x", 3)
        edge(3, "ob--f", 4)
        edge(4, "cp--x", 4)
        edge(4, "cp--x", 5)
        edge(4, "cp--x", 6)
        edge(5, "cb--f", 7)
        edge(6, "cb--f", 8)
        edge(7, "cp--z", 9)
        val (pairs, support) = check(setOf(0))
        assertTrue(0 to 9 in pairs)
        assertTrue(0 to 8 in pairs)
        assertTrue((1..3).all { Triple(it, "op--x", 3) in support })
        g.removeEdge(4, TerminalInputLabel(Term("cp--x")), 5)
        assertFalse(0 to 9 in check(setOf(0)).first)
    }

    @Test
    fun noMarkerAndUnusableBoundaries() {
        edge(0, "ob--f", 1)
        edge(1, "cb--f", 2)
        assertEquals(setOf(0 to 2), check(setOf(0)).first)
        g.addStartVertex(0)
        edge(2, "normal", 0)
        assertFalse(firstCalls(g, emptyList(), listOf("f"), PartialLabels(),
            { _, _ -> error("unexpected pair") }, { _, _, _ -> error("unexpected edge") }))
    }
}
