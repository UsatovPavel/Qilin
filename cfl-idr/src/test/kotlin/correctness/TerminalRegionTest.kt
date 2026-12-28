package correctness

import org.cfl_idr_with_gll.*
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private typealias RegionGraph = InputGraph<Int, TerminalInputLabel>

class TerminalRegionTest {
    private data class Arc(val from: Int, val label: String, val to: Int)

    private fun graph(sources: Set<Int>, edges: List<Arc>, opaque: Boolean = false): RegionGraph {
        val g = if (opaque) object : RegionGraph() {} else RegionGraph()
        for (v in 0..12) g.addVertex(v)
        sources.forEach(g::addStartVertex)
        for ((u, label, v) in edges) g.addEdge(u, TerminalInputLabel(Term(label)), v)
        return g
    }

    private fun arcs(g: RegionGraph) = g.edges.flatMap { (u, es) ->
        es.map { Arc(u, it.label.toString(), it.targetVertex) }
    }.toSet()

    @Test
    fun restoreWholeWordsAndKeepEveryLabelInTheReachedComponent() {
        for (count in listOf(1, 63, 64, 65, 129)) {
            val sources = (1..count).map { -it }.toSet()
            val entry = sources.map { Arc(it, "normal", 2) }
            val edges = entry + listOf(Arc(2, "normal", 3), Arc(2, "op--9", 3),
                Arc(3, "normal", 2), Arc(3, "normal", 4), Arc(4, "normal", 5))
            val isolated = listOf(Arc(6, "normal", 7), Arc(7, "normal", 6))
            for (cut in listOf(false, true)) {
                val live = edges.filterNot { cut && it.to == 2 && it.from == 3 }
                val region = TerminalRegion(graph(sources, live + isolated), true)
                assertTrue(region.split())
                val answers = mutableSetOf<Pair<Int, Int>>()
                val support = mutableSetOf<Arc>()
                // Simulate two GLL ends, including a sink reached again by a region path.
                for (s in sources.filter { it % 2 == 0 }) for (end in listOf(3, 5)) {
                    region.seed(s, end)
                    answers.add(s to end)
                }
                val passes = region.restore({ s, t -> assertTrue(answers.add(s to t)) },
                    { x, label, y -> assertTrue(support.add(Arc(x, label.toString(), y))) })
                assertEquals(sources.flatMap { s -> (2..5).map { s to it } }.toSet(), answers)
                assertEquals(live.toSet(), support)
                assertEquals((count + 63) / 64, passes)
            }
        }
    }

    @Test
    fun pureRegionStartsAtObjectsAndOnlyReachableCyclesSupplySupport() {
        val edges = listOf(Arc(0, "normal", 2), Arc(1, "op--9", 2), Arc(2, "normal", 3),
            Arc(3, "normal", 2), Arc(0, "normal", 4), Arc(5, "normal", 5))
        val seen = mutableSetOf<Arc>()
        val answers = mutableSetOf<Pair<Int, Int>>()
        val core = QueryParser { g, _, _ -> assertTrue(arcs(g).isEmpty()) }
        core.terminalRegion(true).parse(graph(setOf(0, 1), edges),
            { a, b -> assertTrue(answers.add(a to b)) },
            { a, t, b -> assertTrue(seen.add(Arc(a, t.toString(), b))) })
        assertEquals(edges.dropLast(1).toSet(), seen)
        assertEquals(setOf(0 to 2, 0 to 3, 0 to 4, 1 to 2, 1 to 3), answers)
    }

    @Test
    fun mandatoryFieldAndDirectEntryMayEndAtTheSameVertex() {
        val required = listOf(Arc(0, "normal", 2), Arc(2, "ob--1", 3), Arc(3, "cb--1", 4))
        val edges = required + listOf(Arc(0, "normal", 4), Arc(1, "normal", 4), Arc(4, "cp--2", 5))
        val core = QueryParser { g, pair, emit ->
            assertEquals(required.toSet(), arcs(g))
            pair(0, 2)
            pair(0, 4)
            for ((x, t, y) in required) emit(x, Term(t), y)
        }
        val seen = mutableSetOf<Arc>()
        val answers = mutableSetOf<Pair<Int, Int>>()
        core.terminalRegion(false).parse(graph(setOf(0, 1), edges),
            { a, b -> assertTrue(answers.add(a to b)) },
            { a, t, b -> assertTrue(seen.add(Arc(a, t.toString(), b))) })
        assertEquals(edges.toSet(), seen)
        assertEquals(setOf(0 to 2, 0 to 4, 0 to 5, 1 to 4, 1 to 5), answers)
    }

    @Test
    fun deletingTheReturnMovesTheBoundaryWithoutRepairingAMismatch() {
        val starts = setOf(0, 1)
        val before = listOf(Arc(0, "normal", 2), Arc(1, "normal", 2), Arc(2, "op--1", 3),
            Arc(3, "cp--2", 4), Arc(4, "normal", 5), Arc(3, "normal", 6))
        val targets = setOf(4, 5, 6)
        val phase = QueryPhase(starts, targets, true, CallBoundary.PARTIAL, null)
        for (edges in listOf(before, before.filterNot { it.label.startsWith("cp") })) {
            val result = phase.parse(graph(starts, edges))
            assertEquals(setOf(0 to 6, 1 to 6), result.paths.map { it.source to it.target }.toSet())
            assertEquals(before.filter { it.to != 4 && it.to != 5 }.toSet(), arcs(result.graph))
        }
    }

    @Test
    fun ordinaryAndOpaquePhasesAgreeAfterDeletions() {
        val starts = setOf(0, 1)
        val labels = listOf("op--1", "cp--1", "op--2", "normal", "normal", "reset", "cb--1", "ob--1")
        val rng = Random(51)
        repeat(64) {
            val input = List(25) { Arc(rng.nextInt(13), labels.random(rng), rng.nextInt(2, 13)) } +
                listOf(Arc(0, "normal", 2), Arc(1, "normal", 2))
            val targets = if (it % 2 == 0) setOf(1, 4, 8, 12) else setOf(7)
            for (alpha in listOf(true, false)) {
                val phase = QueryPhase(starts, targets, alpha, CallBoundary.PARTIAL, null)
                for (edges in listOf(input, input.filter { rng.nextBoolean() })) {
                    val ref = QueryPhase(starts, targets, alpha, CallBoundary.PARTIAL, null)
                        .parse(graph(starts, edges, true))
                    val result = phase.parse(graph(starts, edges))
                    assertEquals(ref.paths, result.paths)
                    assertEquals(arcs(ref.graph), arcs(result.graph))
                }
            }
        }
    }
}
