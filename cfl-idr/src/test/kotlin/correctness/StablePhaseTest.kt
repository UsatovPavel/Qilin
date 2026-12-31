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

    private fun compare(g: StableGraph, targets: Set<Int> = g.vertices, sources: Set<Int> = setOf(0)): Int {
        val stats = mutableListOf<QueryPhaseStats>()
        val count = { input: StableGraph -> input.edges.values.sumOf { it.size } }
        val alpha = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, Consumer(stats::add))
        val beta = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, Consumer(stats::add))
        var current = g
        var expected = emptySet<org.cfl_idr_with_gll.models.Path<Int>>()
        while (true) {
            val a = alpha.parse(current)
            if (a.paths.isEmpty()) break
            val b = beta.parse(a.graph)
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
        val ordinary = mutableListOf<QueryPhaseStats>()
        val direct = refineQueries(g, sources, targets, Consumer(ordinary::add), CallBoundary.PARTIAL)
        assertEquals(expected, direct)
        assertEquals(stats, ordinary)
        return actual
    }

    @Test
    fun repeatAlphaOnBetaSupportKeepsPhysicalListsAndClearsStarts() {
        val g = StableGraph()
        g.link(0, "cp--1", 1)
        g.link(-1, "cp--1", 1)
        g.link(1, "ob--f", 2)
        g.link(2, "reset", 3)
        g.link(3, "cb--f", 4)
        g.link(3, "cb--f", 5)
        g.link(1, "ob--a", 6)
        g.link(6, "cb--b", 7)
        g.link(1, "ob--b", 8)
        g.link(8, "cb--a", 9)
        val starts = setOf(0, -1)
        val alpha = QueryPhase(starts, g.vertices, true, CallBoundary.PARTIAL, null)
        val beta = QueryPhase(starts, g.vertices, false, CallBoundary.PARTIAL, null)
        val support = beta.parse(alpha.parse(g).graph).graph
        val before = support.edges.mapValues { it.value.toList() }
        val fresh = QueryPhase(starts, g.vertices, true, CallBoundary.PARTIAL, null).parse(support)
        val direct = alpha.parseBetaSupport(support)
        assertEquals(setOf(0, -1, 1, 2, 3, 4, 5), support.vertices)
        assertEquals(before, support.edges)
        assertEquals(emptySet(), support.startVertices)
        assertEquals(fresh.paths, direct.paths)
        assertEquals(fresh.graph.edges.mapValues { it.value.toSet() }, direct.graph.edges.mapValues { it.value.toSet() })
        compare(g, g.vertices, starts)
    }

    @Test
    fun unchangedBetaSkipsBothConfirmationsAndPreservesStatistics() {
        val g = StableGraph()
        g.link(0, "normal", 1)
        g.link(0, "normal", 1)
        g.link(2, "normal", 3)
        assertEquals(2, compare(g))
    }

    @Test
    fun unchangedFirstAlphaDoesNotSkipFieldMatching() {
        val g = StableGraph()
        g.link(0, "normal", 1)
        g.link(0, "ob--f", 2)
        g.link(2, "cb--g", 3)
        g.link(0, "ob--g", 4)
        g.link(4, "cb--f", 5)
        assertEquals(3, compare(g))
        assertEquals(2, compare(g, setOf(3, 5)))
    }

    @Test
    fun compareBeforeMateFilteringEvenForEqualRootCounts() {
        val g = StableGraph()
        g.link(0, "normal", 1)
        g.link(0, "ob--f", 2)
        g.link(2, "ob--f", 1)
        g.link(3, "cb--f", 4)
        assertEquals(3, compare(g, setOf(1)))
        assertEquals(1, compare(g, setOf(4)))
    }

    @Test
    fun stableAlphaReusesOnlySurvivingStartsAndRequestedCopies() {
        val g = StableGraph()
        g.link(0, "normal", 1)
        g.link(-1, "normal", 1)
        g.link(1, "normal", 7)
        g.link(8, "ob--f", 2)
        g.link(2, "cb--g", 3)
        g.link(8, "ob--g", 4)
        g.link(4, "cb--f", 5)
        assertEquals(3, compare(g, setOf(7, 3, 5), setOf(0, -1, 8)))
    }

    @Test
    fun losingOnlyOneParallelLabelStillRequiresBeta() {
        val g = StableGraph()
        g.link(0, "op--1", 1)
        g.link(0, "ob--f", 1)
        g.link(1, "cp--2", 2)
        g.link(1, "normal", 2)
        g.link(2, "cb--g", 3)
        g.link(0, "ob--g", 4)
        g.link(4, "cb--f", 5)
        assertEquals(4, compare(g, setOf(2)))
    }

    @Test
    fun stableAlphaStillNeedsTheFieldIntersection() {
        val g = StableGraph()
        g.link(0, "ob--f", 2)
        g.link(2, "cb--g", 3)
        g.link(0, "ob--g", 4)
        g.link(4, "cb--f", 5)
        g.link(0, "ob--a", 10)
        g.link(10, "ob--b", 11)
        g.link(11, "cb--b", 12)
        g.link(12, "cb--a", 13)
        assertEquals(3, compare(g, setOf(3, 5, 11, 13)))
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
