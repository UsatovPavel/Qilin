package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.QuerySummary
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.simplifyResets
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private typealias CutsGraph = InputGraph<Int, TerminalInputLabel>
private typealias Step = Triple<Int, String, Int>

class StaticCutsTest {
    private fun chain(vararg words: String) = words.mapIndexed { i, label -> Step(i, label, i + 1) }

    private fun graph(links: List<Step>, plain: Boolean = true): CutsGraph {
        // A non-physical input disables all optional graph rewrites.
        val g = if (plain) CutsGraph() else object : CutsGraph() {}
        for ((u, label, v) in links) {
            g.addVertex(u)
            g.addVertex(v)
            g.addEdge(u, TerminalInputLabel(Term(label)), v)
        }
        g.addStartVertex(0)
        return g
    }

    private fun support(summary: QuerySummary) = summary.graph.edges.flatMap { (u, row) ->
        row.map { Step(u, it.label.toString(), it.targetVertex) }
    }.groupingBy { it }.eachCount()

    private fun verify(links: List<Step>, sources: Set<Int> = setOf(0)): QuerySummary {
        fun alpha(plain: Boolean, all: Boolean): QuerySummary {
            val g = graph(links, plain)
            val targets = if (all) g.vertices else setOf(links.last().third)
            return QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null).parse(g)
        }
        for (all in listOf(false, true)) {
            val expected = alpha(false, all)
            val actual = alpha(true, all)
            assertEquals(expected.paths, actual.paths, links.toString())
            assertEquals(support(expected), support(actual), links.toString())
        }
        return alpha(true, true)
    }

    @Test
    fun onlyLastBoundaryIsNeededBetweenMismatchedCalls() {
        val links = chain("reset", "op--a", "reset", "reset", "cp--b", "reset")
        val g = graph(links)
        assertEquals(mapOf(0 to setOf(1), 2 to setOf(3), 5 to setOf(6)), simplifyResets(g))
        assertEquals("reset", g.edges.getValue(3).single().label.toString())
        assertTrue(Path(0, 6) in verify(links).paths)
    }

    @Test
    fun parallelPhysicalLabelsAndUnknownTransfersStayIntact() {
        val parallel = listOf(Step(0, "normal", 1), Step(0, "reset", 1))
        assertTrue(simplifyResets(graph(parallel)).isEmpty())
        assertTrue(simplifyResets(graph(chain("reset", "opaque"))).isEmpty())
        verify(parallel)
    }

    @Test
    fun restoreLabelsAfterMergingStartsAndNeutralChains() {
        verify(listOf(Step(0, "normal", 2), Step(1, "reset", 2), Step(2, "reset", 3),
            Step(3, "normal", 4), Step(4, "reset", 5)), setOf(0, 1))
    }

    @Test
    fun oddParityCyclesAndAlternativeReturns() {
        val links = chain("ob--f", "op--a", "reset", "reset", "cp--b", "cb--f")
        verify(links + listOf(Step(3, "op--a", 3), Step(3, "cp--b", 5), Step(4, "normal", 2)))
        verify(links + listOf(Step(1, "ob--g", 2), Step(5, "cb--g", 6)))
    }

    @Test
    fun randomSupportMatchesAllResets() {
        val labels = listOf("normal", "reset", "reset", "op--a", "cp--a", "cp--b", "ob--f", "cb--f")
        repeat(100) {
            val r = Random(it)
            verify(chain("normal", "reset", "normal") +
                List(10) { Step(r.nextInt(7), labels.random(r), r.nextInt(7)) })
        }
    }
}
