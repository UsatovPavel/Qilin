package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.grammar.PartialLabels
import org.cfl_idr_with_gll.grammar.dyckBetaGrammar
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BetaBlocksTest {
    @Test
    fun outerRuleStartsWithOneBlockIncludingAnEmptyBlock() {
        val grammar = dyckBetaGrammar(
            DefaultTerminalFormat, listOf("1"), listOf("f"), PartialLabels(reset = true, transfer = true)
        )
        val start = (grammar.rsm.nonterminalEdgesStorage.single().symbol as Nonterminal).startState
        assertEquals(
            setOf("normal", "reset", "op--1", "cp--1", "ob--f", "pass", "put"),
            start.terminalEdgesStorage.map { it.symbol.toString() }.toSet()
        )
        assertTrue(start.isFinal)
        assertTrue(start.nonterminalEdgesStorage.isEmpty())
    }

    @Test
    fun sharedPositionMayTransferOnlyOutsideTheField() {
        val graph = InputGraph<Int, TerminalInputLabel>()
        for (v in 0..8) graph.addVertex(v)
        fun edge(from: Int, label: String, to: Int) = graph.addEdge(from, TerminalInputLabel(Term(label)), to)
        edge(0, "normal", 2)
        edge(1, "ob--x", 2)
        edge(2, "pass", 3)
        edge(3, "cb--x", 4)
        edge(2, "reset", 5)
        edge(5, "cb--x", 6)
        edge(6, "put", 7)
        edge(7, "take", 8)
        val beta = QueryPhase(setOf(0, 1), setOf(3, 4, 6, 8), false, CallBoundary.PARTIAL, null)
        val result = beta.parse(graph)
        assertEquals(setOf(Path(0, 3), Path(1, 6), Path(1, 8)), result.paths)
        assertTrue(4 !in result.graph.vertices)
    }
}
