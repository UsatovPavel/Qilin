package correctness

import org.cfl_idr_with_gll.*
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.random.Random

private typealias TestGraph = InputGraph<Int, TerminalInputLabel>

class UnionSupportTest {
    private val sources = linkedSetOf(0, 1, 2, 3)
    private fun graph() = TestGraph().apply { for (v in 0..15) addVertex(v) }
    private fun TestGraph.edge(x: Int, label: String, y: Int) = addEdge(x, TerminalInputLabel(Term(label)), y)

    private fun snapshot(g: TestGraph) = g.vertices.associateWith { x ->
        g.getEdges(x).map { it.label.toString() to it.targetVertex }.toSet()
    }

    private fun compare(g: TestGraph, targets: Set<Int>) {
        val original = snapshot(g)
        val pivot = checkNotNull(unionStart(g, sources, targets))
        fun phases() = listOf(true, false).map { QueryPhase(sources, targets, it, CallBoundary.PARTIAL, null) }
        val observed = mutableListOf<QueryPhaseStats>()
        val baseline = listOf(true, false).map { call ->
            QueryPhase(sources, targets, call, CallBoundary.PARTIAL) { observed.add(it) }
        }
        val merged = phases()
        var current = g
        var n = 0
        var done = false
        while (!done) {
            val before = current.edges.values.sumOf { it.size }
            for (p in 0..1) {
                val a = baseline[p].parse(current)
                val b = merged[p].support(current, pivot)
                n++
                assertEquals(snapshot(a.graph), snapshot(b.graph))
                assertEquals(a.paths.map { it.target }.toSet(), b.paths.map { it.target }.toSet())
                assertTrue(b.paths.all { it.source == pivot })
                current = a.graph
                if (a.paths.isEmpty()) {
                    done = true
                    break
                }
            }
            if (current.edges.values.sumOf { it.size } == before) done = true
            check(n < 100)
        }
        val exact = mutableListOf<QueryPhaseStats>()
        val expected = getQueryMRWithPartialCalls(g, sources, targets) { exact.add(it) }
        assertEquals(observed, exact)
        assertEquals(expected, getQueryMRWithPartialCalls(g, sources, targets))
        assertEquals(original, snapshot(g))
    }

    @Test
    fun liftSharedAndDistinctFirstEdgesBeforeRestoringCopies() {
        val g = graph().apply {
            edge(1, "normal", 4)
            edge(2, "normal", 4)
            edge(2, "normal", 5)
            edge(3, "normal", 6)
            edge(4, "normal", 7)
            edge(7, "op--9", 7)
            edge(7, "cp--9", 8)
            edge(6, "ob--1", 9)
            edge(9, "cb--1", 10)
        }
        compare(g, setOf(8, 10))
        compare(g, setOf(15))
        val stats = mutableListOf<QueryPhaseStats>()
        getQueryMRWithPartialCalls(g, sources, setOf(4, 5, 6)) { stats.add(it) }
        assertEquals(4, stats.first().roots)
    }

    @Test
    fun finalIntersectionRequiresTheSameObject() {
        val g = graph().apply {
            edge(1, "normal", 4)
            edge(2, "normal", 5)
            edge(4, "op--1", 6)
            edge(5, "op--2", 7)
            edge(6, "ob--1", 8)
            edge(7, "ob--2", 8)
            edge(8, "cb--2", 9)
            edge(9, "cp--1", 11)
            edge(8, "cb--1", 10)
            edge(10, "cp--2", 12)
        }
        compare(g, setOf(11, 12))
        assertTrue(getQueryMRWithPartialCalls(g, sources, setOf(11, 12)).isEmpty())
        assertEquals(setOf(Path(1, 4), Path(2, 5)), getQueryMRWithPartialCalls(g, sources, setOf(4, 5, 11, 12)))
    }

    @Test
    fun rejectIncomingEdgesNonNeutralStartsAndOverlappingQueries() {
        val g = graph().apply { edge(1, "normal", 4) }
        assertNull(unionStart(g, sources, setOf(1)))
        g.edge(2, "op--1", 6)
        assertNull(unionStart(g, sources, setOf(6)))
        val h = graph().apply { edge(1, "normal", 4); edge(4, "normal", 2) }
        assertNull(unionStart(h, sources, setOf(4)))
        assertEquals(setOf(Path(1, 4)), getQueryMRWithPartialCalls(h, sources, setOf(4)))
    }

    @Test
    fun randomSupportIncludingCyclesAndReset() {
        val rng = Random(57)
        val labels = listOf("normal", "reset", "op--1", "cp--1", "ob--1", "cb--1")
        repeat(64) {
            val g = graph()
            repeat(8) { g.edge(rng.nextInt(4), "normal", rng.nextInt(4, 16)) }
            repeat(30) { g.edge(rng.nextInt(4, 16), labels.random(rng), rng.nextInt(4, 16)) }
            compare(g, setOf(6, 8, 9, 15))
        }
    }
}
