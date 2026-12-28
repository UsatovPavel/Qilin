package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.QueryPhaseStats
import org.cfl_idr_with_gll.getQueryMRWithPartialCalls
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import java.util.function.Consumer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.random.Random

private typealias AnswersGraph = InputGraph<Int, TerminalInputLabel>

class GroupedAnswersTest {
    private fun AnswersGraph.link(from: Int, label: String, to: Int) {
        addVertex(from)
        addVertex(to)
        addEdge(from, TerminalInputLabel(Term(label)), to)
    }

    private val sources = setOf(0, 1)

    @Test
    fun matchThroughARequestedChildWhenTheFieldPhaseUsesAnotherRoot() {
        val g = AnswersGraph()
        for (s in sources) g.link(s, "normal", 51)
        g.link(51, "cp--a", 62)
        g.link(62, "op--b", 8)
        g.link(8, "normal", 9)
        g.link(8, "normal", 10)
        g.link(10, "normal", 11)
        for (targets in listOf(setOf(9), setOf(9, 11), setOf(8, 9, 11), setOf(51, 8, 9, 11))) {
            val stats = mutableListOf<QueryPhaseStats>()
            val paths = getQueryMRWithPartialCalls(g, sources, targets, Consumer(stats::add))
            val expected = sources.flatMap { s -> targets.map { Path(s, it) } }.toSet()
            assertEquals(expected, paths)
            assertEquals(paths, expected)
            assertEquals(expected.hashCode(), paths.hashCode())
            assertEquals(expected.size, paths.toList().size)
            assertTrue(stats.all { it.roots == expected.size })
            val untyped: Set<Any?> = paths
            assertFalse(Path(0L, 9L) in untyped)
            assertFalse(Path(0, 62) in paths)
        }
    }

    @Test
    fun snapshotsSurviveChangesToTheGroupAndPreserveUnrequestedSupport() {
        val targets = setOf(Int.MIN_VALUE, Int.MAX_VALUE)
        val q = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        fun revision(linked: Boolean): AnswersGraph {
            val g = AnswersGraph()
            for (s in sources) g.link(s, "normal", 3)
            g.link(3, "normal", Int.MIN_VALUE)
            g.link(3, "normal", -7)
            g.addVertex(Int.MAX_VALUE)
            if (linked) g.link(-7, "normal", Int.MAX_VALUE)
            return g
        }
        val old = q.parse(revision(true))
        val next = q.parse(revision(false))
        assertEquals(2, next.paths.size)
        assertEquals(setOf(-7, Int.MIN_VALUE), next.graph.getEdges(3).map { it.targetVertex }.toSet())
        assertEquals(sources.flatMap { s -> targets.map { Path(s, it) } }.toSet(), old.paths)
        assertEquals(next.paths, old.paths.commonPaths(next.paths))
    }

    @Test
    fun compareCallsFieldsAndCyclesAgainstUncompressedQueries() {
        val random = Random(76)
        val labels = listOf("normal", "op--a", "cp--b", "ob--f", "cb--g", "op--b", "cp--a")
        repeat(64) {
            val g = AnswersGraph()
            val plain = object : AnswersGraph() {}
            fun add(u: Int, label: String, v: Int) {
                g.link(u, label, v)
                plain.link(u, label, v)
            }
            for (s in sources) add(s, "normal", 2)
            for (i in 3..10) add(random.nextInt(2, i), labels.random(random), i)
            add(10, "op--a", 3)
            add(3, "normal", 11)
            add(11, "normal", 12)
            val requested = (2..12).filter { random.nextBoolean() }.toSet()
            var current: AnswersGraph = plain
            var expected = emptySet<Path<Int>>()
            while (true) {
                val before = current.edges.values.sumOf { it.size }
                fun parse(alpha: Boolean): Set<Path<Int>> {
                    val opaque = object : AnswersGraph() {}
                    current.vertices.forEach(opaque::addVertex)
                    for ((u, edges) in current.edges) {
                        for (edge in edges) opaque.addEdge(u, edge.label, edge.targetVertex)
                    }
                    val result = QueryPhase(sources, requested, alpha, CallBoundary.PARTIAL, null).parse(opaque)
                    current = result.graph
                    return result.paths
                }
                val a = parse(true)
                if (a.isEmpty()) break
                val b = parse(false)
                if (b.isEmpty()) break
                if (before == current.edges.values.sumOf { it.size }) {
                    expected = a intersect b
                    break
                }
            }
            assertEquals(expected, getQueryMRWithPartialCalls(g, sources, requested))
        }
    }

    @Test
    fun doNotExposeATransferHelperAsARequestedDestination() {
        val g = AnswersGraph()
        for (s in sources) g.link(s, "normal", 2)
        g.link(2, "put", 3)
        g.link(3, "take", 4)
        g.link(4, "normal", 5)
        g.link(5, "normal", 6)
        val paths = getQueryMRWithPartialCalls(g, sources, setOf(5, 6))
        assertEquals(sources.flatMap { s -> listOf(Path(s, 5), Path(s, 6)) }.toSet(), paths)
    }
}
