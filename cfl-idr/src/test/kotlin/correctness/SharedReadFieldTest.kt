package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.sharedReadField
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private typealias ReadGraph = InputGraph<Int, TerminalInputLabel>

class SharedReadFieldTest {
    private fun ReadGraph.link(u: Int, label: String, v: Int) {
        addVertex(u)
        addVertex(v)
        addEdge(u, TerminalInputLabel(Term(label)), v)
    }

    @Test
    fun keepBothSuffixesToTheSameEndThenRemoveOne() {
        fun beta() = QueryPhase(setOf(0, 1), setOf(6), false, CallBoundary.PARTIAL, null)
        fun graph(g: ReadGraph, revision: Int): ReadGraph {
            for (v in 0..6) g.addVertex(v)
            g.link(0, "ob--x", 2)
            if (revision < 2) g.link(1, "ob--x", 2)
            g.link(0, "ob--x", 3)
            g.link(2, "cb--x", 4)
            g.link(2, "cb--x", 5)
            g.link(3, "cb--x", 5)
            g.link(4, "normal", 6)
            if (revision == 0) g.link(5, "normal", 6)
            g.link(6, "ob--x", 2)
            return g
        }
        val session = beta()
        for (revision in 0..2) {
            val expected = beta().parse(graph(object : ReadGraph() {}, revision))
            val actual = session.parse(graph(ReadGraph(), revision))
            assertEquals(expected.paths, actual.paths)
            assertEquals(expected.graph.vertices, actual.graph.vertices)
            for (v in 0..6) {
                fun edges(g: ReadGraph) = g.edges[v].orEmpty().map { it.label.toString() to it.targetVertex }.toSet()
                assertEquals(edges(expected.graph), edges(actual.graph))
            }
            // The read itself still justifies the intermediate end at 5.
            assertEquals(true, actual.graph.edges[2].orEmpty().any { it.targetVertex == 5 })
            assertEquals(revision == 0, actual.graph.edges[5].orEmpty().any { it.targetVertex == 6 })
        }
    }

    @Test
    fun noCommonBaseNeedsNoHelper() {
        fun graph(g: ReadGraph): ReadGraph {
            g.link(0, "ob--x", 1)
            g.link(1, "cb--x", 2)
            g.link(2, "normal", 3)
            return g
        }
        fun beta() = QueryPhase(setOf(0), setOf(3), false, CallBoundary.PARTIAL, null)
        val input = graph(ReadGraph())
        assertNull(sharedReadField(input))
        val expected = beta().parse(graph(object : ReadGraph() {}))
        val actual = beta().parse(input)
        assertEquals(expected.paths, actual.paths)
        assertEquals(expected.graph.edges, actual.graph.edges)
    }

    @Test
    fun countDistinctWritersAndBasesRatherThanParallelEdges() {
        val g = ReadGraph()
        repeat(3) { g.link(0, "ob--0", 2) }
        g.link(0, "ob--0", 3)
        g.link(2, "cb--0", 4)
        assertNull(sharedReadField(g))
        for (f in listOf("z", "a")) {
            for (s in 0..1) g.link(s, "ob--$f", 2)
            g.link(2, "cb--$f", 4)
        }
        assertEquals("a", sharedReadField(g))
        g.link(3, "cb--z", 4)
        assertEquals("z", sharedReadField(g))
    }

    @Test
    fun preserveAllReasonsForOneEndAcrossRevisions() {
        val sources = setOf(0, 1, 2)
        val targets = (3..11).toSet()
        fun beta() = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null)
        val session = beta()
        fun graph(opaque: Boolean, revision: Int): ReadGraph {
            val g = if (opaque) object : ReadGraph() {} else ReadGraph()
            for (v in 0..11) g.addVertex(v)
            g.link(0, "ob--x", 3)
            g.link(1, "ob--x", 3)
            g.link(2, "op--a", 9)
            g.link(9, "ob--x", 3)
            g.link(0, "ob--x", 10)
            g.link(10, "normal", 3)
            g.link(3, "cb--x", 4)
            g.link(3, "ob--y", 5)
            g.link(5, "cb--y", 6)
            if (revision < 2) g.link(6, "cb--x", 4)
            g.link(4, "normal", 7)
            g.link(7, "ob--x", 3)
            g.link(7, "normal", 11)
            if (revision == 0) g.link(3, "normal", 8)
            g.link(8, "cb--x", 4)
            return g
        }
        fun support(g: ReadGraph) = g.edges.flatMap { (u, es) ->
            es.map { Triple(u, it.label.toString(), it.targetVertex) }
        }.toSet()
        for (revision in 0..2) {
            val actual = session.parse(graph(false, revision))
            val expected = beta().parse(graph(true, revision))
            assertEquals(expected.paths, actual.paths)
            assertEquals(expected.graph.vertices, actual.graph.vertices)
            assertEquals(support(expected.graph), support(actual.graph))
            assertEquals(revision < 2, Triple(6, "cb--x", 4) in support(actual.graph))
        }
    }
}
