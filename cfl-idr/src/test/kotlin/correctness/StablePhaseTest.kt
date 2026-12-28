package correctness

import org.cfl_idr_with_gll.*
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import java.util.BitSet
import java.util.function.Consumer
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

private typealias StableGraph = InputGraph<Int, TerminalInputLabel>

class StablePhaseTest {
    private fun StableGraph.link(a: Int, label: String, b: Int) {
        addVertex(a)
        addVertex(b)
        addEdge(a, TerminalInputLabel(Term(label)), b)
    }

    private fun compare(g: StableGraph, targets: Set<Int> = g.vertices): Int {
        val sources = setOf(0)
        val stats = mutableListOf<QueryPhaseStats>()
        val count = { input: StableGraph -> input.edges.values.sumOf { it.size } }
        val alpha = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, Consumer(stats::add))
        val beta = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, Consumer(stats::add))
        var current = g
        var expected = emptySet<org.cfl_idr_with_gll.models.Path<Int>>()
        while (true) {
            val a = beta.parse(current)
            if (a.paths.isEmpty()) break
            val b = alpha.parse(a.graph)
            if (b.paths.isEmpty()) break
            if (count(b.graph) == count(current)) {
                expected = a.paths.commonPaths(b.paths)
                break
            }
            current = b.graph
        }
        var actual = 0
        val observed = mutableListOf<QueryPhaseStats>()
        val result = refineQueries(g, sources, targets, Consumer(observed::add), CallBoundary.PARTIAL) { phase, graph ->
            actual++
            phase.parse(graph)
        }
        assertEquals(expected, result)
        assertEquals(stats, observed)
        return actual
    }

    @Test
    fun fieldsRemoveConflictingAccessesBeforeCalls() {
        val g = StableGraph()
        g.link(0, "normal", 1)
        g.link(0, "ob--f", 2)
        g.link(2, "cb--g", 3)
        g.link(0, "ob--g", 4)
        g.link(4, "cb--f", 5)
        val stats = mutableListOf<QueryPhaseStats>()
        val inputs = mutableListOf<Int>()
        val result = refineQueries(g, setOf(0), setOf(1, 3, 5), Consumer(stats::add), CallBoundary.PARTIAL) { p, input ->
            inputs.add(input.edges.values.sumOf { it.size })
            p.parse(input)
        }
        assertEquals(setOf(0 to 1), result.map { it.source to it.target }.toSet())
        assertEquals(listOf(5, 1), inputs)
        assertEquals(listOf("beta", "alpha", "beta", "alpha"), stats.map { it.phase })
        assertEquals(listOf(5L, 1L, 1L, 1L), stats.map { it.logicalEdges })
        assertEquals(1, compare(g, setOf(3, 5)))
    }

    @Test
    fun unchangedAlphaSkipsBothConfirmationsAndPreservesStatistics() {
        val g = StableGraph()
        g.link(0, "normal", 1)
        g.link(0, "normal", 1)
        g.link(2, "normal", 3)
        assertEquals(2, compare(g))
    }

    @Test
    fun unchangedFirstBetaDoesNotSkipCallMatching() {
        val g = StableGraph()
        g.link(0, "normal", 1)
        g.link(0, "op--1", 2)
        g.link(2, "cp--2", 3)
        assertEquals(4, compare(g))
        assertEquals(2, compare(g, setOf(3)))
    }

    @Test
    fun missingFieldReadLeavesOnlyTheDirectAssignment() {
        val g = StableGraph()
        g.link(0, "normal", 1)
        g.link(0, "ob--f", 2)
        g.link(2, "ob--f", 1)
        g.link(3, "cb--f", 4)
        assertEquals(2, compare(g, setOf(1)))
        assertEquals(1, compare(g, setOf(4)))
    }

    @Test
    fun compareBeforeMateFilteringEvenForEqualRootCounts() {
        val g = StableGraph()
        g.link(0, "normal", 1)
        g.link(0, "ob--f", 2)
        g.link(2, "ob--f", 1)
        g.link(1, "op--1", 3)
        g.link(3, "cp--2", 4)
        g.link(4, "cb--f", 5)
        g.link(5, "cb--f", 6)
        // Calls remove both reads. The next field phase loses the two
        // unmatched writes in mate filtering, despite keeping target 1.
        assertEquals(4, compare(g, setOf(1)))
    }

    @Test
    fun aLostVirtualEdgeStillRequiresTheFullLoop() {
        val g = CallLoopInputGraph()
        g.link(0, "normal", 1)
        g.addVertex(2)
        g.addCallLoops(2, true, BitSet().apply { set(7) })
        var calls = 0
        val stats = mutableListOf<QueryPhaseStats>()
        refineQueries(g, setOf(0), setOf(1), Consumer(stats::add), CallBoundary.PARTIAL) { p, input ->
            calls++
            p.parse(input)
        }
        assertEquals(4, calls)
        assertEquals(listOf("alpha", "beta", "alpha", "beta"), stats.map { it.phase })
        assertEquals(listOf(2L, 1L, 1L, 1L), stats.map { it.logicalEdges })
    }

    @Test
    fun compareWithCompleteRoundsIncludingStats() {
        val random = Random(9)
        val labels = listOf("normal", "normal", "op--1", "cp--2", "ob--a", "cb--a", "ob--b", "cb--b", "reset")
        repeat(80) {
            val g = StableGraph()
            g.link(0, "normal", 1)
            repeat(20) { g.link(random.nextInt(10), labels.random(random), random.nextInt(10)) }
            compare(g, g.vertices.filterTo(hashSetOf(1)) { random.nextBoolean() })
        }
    }
}
