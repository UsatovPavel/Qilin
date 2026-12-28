package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private typealias TransferGraph = InputGraph<Int, TerminalInputLabel>

class BetaTransferEndsTest {
    private data class Arc(val u: Int, val label: String, val v: Int)
    private val sources = setOf(0, 1)
    private val targets = (2..13).toSet() - 6
    private val write = Arc(2, "put", 6)
    private val read = Arc(6, "take", 7)
    private val transfer = listOf(
        Arc(0, "normal", 2), Arc(1, "normal", 2), Arc(2, "normal", 3),
        Arc(2, "pass", 3), Arc(3, "pass", 4), Arc(4, "pass", 3), write, read,
        Arc(7, "ob--f", 8), Arc(8, "ob--g", 9), Arc(9, "cb--g", 10), Arc(10, "cb--f", 11),
        Arc(8, "pass", 12), Arc(12, "cb--f", 13)
    )

    private fun graph(edges: List<Arc>, opaque: Boolean = false): TransferGraph {
        val g = if (opaque) object : TransferGraph() {} else TransferGraph()
        for (v in 0..13) g.addVertex(v)
        for ((u, l, v) in edges) g.addEdge(u, TerminalInputLabel(Term(l)), v)
        return g
    }

    private fun arcs(g: TransferGraph) = g.edges.flatMap { (u, es) ->
        es.map { Arc(u, it.label.toString(), it.targetVertex) }
    }.toSet()

    private fun beta() = QueryPhase(sources, targets, false, CallBoundary.PARTIAL, null)

    @Test
    fun supportsAlternativeAndCyclicTransfersButNotATransferInsideAField() {
        val result = beta().parse(graph(transfer))
        for (s in sources) {
            assertTrue(Path(s, 3) in result.paths)
            assertTrue(Path(s, 4) in result.paths)
            assertTrue(Path(s, 11) in result.paths)
            assertFalse(Path(s, 13) in result.paths)
        }
        assertEquals(transfer.filter { it.v < 12 }.toSet(), arcs(result.graph))
    }

    @Test
    fun losingTheOnlyTransferAndSwitchingToAnIncomingStartPreserveSupport() {
        val session = beta()
        val incoming = transfer + Arc(4, "pass", 0)
        val noTransfers = transfer.filter { it.label !in setOf("put", "take", "pass") }
        val revisions = listOf(transfer, transfer - read, transfer - write, noTransfers, incoming, transfer)
        for (edges in revisions) {
            val result = session.parse(graph(edges))
            val ref = beta().parse(graph(edges, true))
            assertEquals(ref.paths, result.paths)
            assertEquals(ref.graph.vertices, result.graph.vertices)
            assertEquals(arcs(ref.graph), arcs(result.graph))
            assertEquals(write in edges && read in edges, Path(0, 11) in result.paths)
        }
    }
}
