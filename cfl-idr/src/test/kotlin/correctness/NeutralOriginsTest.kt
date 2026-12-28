package correctness

import org.cfl_idr_with_gll.*
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private typealias OriginGraph = InputGraph<Int, TerminalInputLabel>

class NeutralOriginsTest {
    private val sources = setOf(0, 1)
    private data class Arc(val u: Int, val label: String, val v: Int)

    private fun graph(edges: List<Arc>, opaque: Boolean = false): OriginGraph {
        val g = if (opaque) object : OriginGraph() {} else OriginGraph()
        for (v in 0..12) g.addVertex(v)
        sources.forEach(g::addStartVertex)
        for ((u, l, v) in edges) g.addEdge(u, TerminalInputLabel(Term(l)), v)
        return g
    }

    private fun arcs(g: OriginGraph) = g.edges.flatMap { (u, es) ->
        es.map { Arc(u, it.label.toString(), it.targetVertex) }
    }.toSet()

    private val input = listOf(
        Arc(0, "normal", 2), Arc(1, "normal", 3), Arc(0, "ob--f", 3),
        Arc(2, "normal", 4), Arc(3, "op--9", 4), Arc(2, "normal", 5), Arc(3, "cp--9", 5),
        Arc(4, "normal", 6), Arc(5, "normal", 6), Arc(6, "normal", 4),
        Arc(6, "cb--f", 7), Arc(4, "cb--g", 7), Arc(9, "ob--g", 7),
        Arc(2, "normal", 8), Arc(3, "normal", 8), Arc(9, "normal", 8)
    )

    @Test
    fun identicalExternalOriginsCanCrossDifferentInternalEdges() {
        val accepted = mutableSetOf<Pair<Int, Int>>()
        val support = mutableSetOf<Arc>()
        val parser = QueryParser { core, pair, emit ->
            val rep = core.vertices.intersect(setOf(4, 5, 6)).single()
            assertTrue(core.vertices.containsAll(setOf(2, 3, 7, 8, 9)))
            assertTrue(Arc(rep, "normal", rep) in arcs(core))
            val ref = QueryPhase(sources, core.vertices, false, CallBoundary.PARTIAL, null)
                .parse(graph(arcs(core).toList(), true))
            for (p in ref.paths) pair(p.source, p.target)
            for ((u, es) in ref.graph.edges) for (edge in es) emit(u, edge.label.terminal, edge.targetVertex)
        }
        parser.neutralOrigins().parse(graph(input), { s, v -> assertTrue(accepted.add(s to v)) },
            { u, label, v -> assertTrue(support.add(Arc(u, label.toString(), v))) })
        val ref = QueryPhase(sources, (0..12).toSet(), false, CallBoundary.PARTIAL, null).parse(graph(input, true))
        assertEquals(ref.paths.map { it.source to it.target }.toSet(), accepted)
        assertEquals(arcs(ref.graph), support)
        assertTrue(0 to 7 in accepted)
        assertFalse(1 to 7 in accepted)
        assertFalse(Arc(4, "cb--g", 7) in support)
    }

    @Test
    fun differentLabelsAndOutgoingFieldsSplitAfterRemovingOneEntry() {
        val targets = setOf(5, 7)
        val session = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null)
        for (edges in listOf(input, input - Arc(3, "cp--9", 5), input)) {
            val result = session.parse(graph(edges))
            val ref = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null).parse(graph(edges, true))
            assertEquals(ref.paths, result.paths)
            assertEquals(arcs(ref.graph), arcs(result.graph))
        }
    }

    @Test
    fun identicalExternalSetsOnlyConsumeTheBudgetOnce() {
        val entries = (100..119).flatMap { v ->
            listOf(Arc(0, "normal", v), Arc(v, "normal", 200), Arc(v, "normal", 201))
        }
        val joins = (202..241).flatMap { v ->
            listOf(Arc(200, "normal", v), Arc(201, "normal", v))
        }
        val g = graph(entries + joins)
        for (v in 100..241) g.addVertex(v)
        val parser = QueryParser { core, _, _ ->
            assertEquals(setOf(200), core.vertices.intersect((200..241).toSet()))
        }
        parser.neutralOrigins().parse(g, { _, _ -> }, { _, _, _ -> })
    }

    @Test
    fun skipQuadraticOriginSetsBeforeProjectingEvenOneTwin() {
        val chain = (0 until 60).flatMap { i ->
            listOf(Arc(0, "normal", 100 + i), Arc(100 + i, "normal", 200 + i)) +
                if (i > 0) listOf(Arc(199 + i, "normal", 200 + i)) else emptyList()
        }
        val g = graph(chain + Arc(100, "normal", 300))
        for (v in 100..300) g.addVertex(v)
        val parser = QueryParser { core, _, _ -> assertTrue(core === g) }
        parser.neutralOrigins().parse(g, { _, _ -> }, { _, _, _ -> })
    }

    @Test
    fun successfulTransfersCertifyAnEntryButNeverTheirMiddleVertex() {
        val entries = listOf(Arc(0, "pass", 2), Arc(1, "put", 10), Arc(10, "take", 3))
        val edges = entries + listOf(Arc(2, "normal", 4), Arc(2, "normal", 5),
            Arc(3, "normal", 4), Arc(3, "normal", 5), Arc(4, "normal", 6), Arc(5, "normal", 6))
        val parser = QueryParser { core, _, _ ->
            assertTrue(10 in core.vertices)
            assertTrue(arcs(core).containsAll(entries))
            assertEquals(1, setOf(4, 5).intersect(core.vertices).size)
        }
        parser.neutralOrigins().parse(graph(edges), { _, _ -> }, { _, _, _ -> })
        for (extra in listOf(Arc(2, "normal", 10), Arc(10, "normal", 4))) {
            val g = graph(edges + extra)
            QueryParser { core, _, _ -> assertTrue(core === g) }
                .neutralOrigins().parse(g, { _, _ -> }, { _, _, _ -> })
        }
        val real = QueryPhase(sources, (0..12).toSet(), false, CallBoundary.PARTIAL, null)
        val got = real.parse(graph(edges))
        val ref = QueryPhase(sources, (0..12).toSet(), false, CallBoundary.PARTIAL, null)
            .parse(graph(edges, true))
        assertEquals(ref.paths, got.paths)
        assertEquals(arcs(ref.graph), arcs(got.graph))
        assertFalse(got.paths.any { it.target == 10 })
    }

    @Test
    fun fallbackWhenAnEdgeReturnsToAStart() {
        val g = graph(input + Arc(3, "normal", 0))
        val parser = QueryParser { core, _, _ -> assertEquals(arcs(g), arcs(core)) }
        parser.neutralOrigins().parse(g, { _, _ -> }, { _, _, _ -> })
    }

    @Test
    fun compareFreshPhasesWithAndWithoutCopyExpansion() {
        val rng = Random(85)
        val labels = listOf("normal", "normal", "cp--9", "op--9", "reset", "cb--f", "ob--f")
        repeat(72) {
            val targets = if (it % 2 == 0) setOf(2, 6, 8) else (2..12).toSet()
            val more = List(12) { Arc(rng.nextInt(13), labels.random(rng), rng.nextInt(2, 13)) }
            val session = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null)
            for (edges in listOf(input + more, input + more.take(3), input)) {
                val got = session.parse(graph(edges))
                val ref = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null).parse(graph(edges, true))
                assertEquals(ref.paths, got.paths)
                assertEquals(ref.graph.vertices, got.graph.vertices)
                assertEquals(arcs(ref.graph), arcs(got.graph))
            }
        }
    }
}
