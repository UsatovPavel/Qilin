package parser

import org.junit.jupiter.api.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.parser.Gll
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import org.ucfs.sppf.node.RsmRange
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WrapperReturnTest {
    private val a = Term("a")
    private val b = Term("b")

    private fun start(name: String, epsilon: Boolean = false): RsmState {
        val symbol = Nonterminal(name)
        return RsmState(symbol, isStart = true, isFinal = epsilon).also { symbol.startState = it }
    }

    private fun wrapper(child: RsmState): RsmState = start("wrapper").apply {
        addEdge(child.nonterminal, RsmState(nonterminal, isFinal = true))
    }

    private fun checkRanges(
        root: RsmState,
        graph: InputGraph<Int, TerminalInputLabel>,
        expected: Set<Pair<Int, Int>>
    ) {
        val result = Gll.gll(root, graph, reachabilityOnly = true).parse()
        val rsm = RsmRange(root, root.nonterminalEdgesStorage.first().destinationState)
        assertEquals(expected.size, result.size)
        val first = result.toList()
        assertEquals(first, result.toList())
        for (range in first) {
            assertTrue(range in result)
            assertEquals(rsm, range.rsmRange)
        }
        assertEquals(expected, first.map { it.inputRange!!.from to it.inputRange!!.to }.toSet())
    }

    @Test
    fun sharedRecursiveChildDeliversOldAndNewEnds() {
        val child = start("child", epsilon = true)
        val next = RsmState(child.nonterminal)
        child.addEdge(a, next)
        next.addEdge(child.nonterminal, RsmState(child.nonterminal, isFinal = true))
        val graph = InputGraph<Int, TerminalInputLabel>()
        for (id in 0..2) {
            repeat(2) { graph.addStartVertex(id) }
            repeat(2) { graph.addEdge(id, TerminalInputLabel(a), (id + 1) % 3) }
        }
        checkRanges(wrapper(child), graph, (0..2).flatMap { x -> (0..2).map { x to it } }.toSet())
        checkRanges(wrapper(start("empty")), graph, emptySet())
    }

    @Test
    fun twoChildRulesCanReturnTheSameEnd() {
        val root = wrapper(start("first", epsilon = true))
        val end = root.nonterminalEdgesStorage.single().destinationState
        root.addEdge(start("second", epsilon = true).nonterminal, end)
        val graph = InputGraph<Int, TerminalInputLabel>()
        graph.addStartVertex(0)
        checkRanges(root, graph, setOf(0 to 0))
    }

    @Test
    fun lateInternalCallerNeedsTheCompletedWrapperEvenWithAnEqualEntry() {
        for (alias in listOf(false, true)) {
            val child = start("child", epsilon = true)
            val root = wrapper(child)
            val callee = if (alias) Nonterminal("alias").also { it.startState = root.copy() } else root.nonterminal
            val before = RsmState(child.nonterminal)
            val after = RsmState(child.nonterminal)
            child.addEdge(a, before)
            before.addEdge(callee, after)
            after.addEdge(b, RsmState(child.nonterminal, isFinal = true))
            val graph = InputGraph<Int, TerminalInputLabel>()
            // Whichever wrapper runs first, the other one must replay its completed end.
            for (id in 0..1) {
                graph.addStartVertex(id)
                graph.addEdge(id, TerminalInputLabel(a), 1 - id)
                graph.addEdge(id, TerminalInputLabel(b), id + 2)
            }
            checkRanges(root, graph, setOf(0 to 0, 1 to 1, 0 to 3, 1 to 2))
        }
    }

    @Test
    fun aFinalWithOutgoingEdgesStillConsumesInput() {
        val root = wrapper(start("child", epsilon = true))
        val end = root.nonterminalEdgesStorage.single().destinationState
        end.addEdge(a, end)
        val graph = InputGraph<Int, TerminalInputLabel>()
        graph.addStartVertex(0)
        graph.addEdge(0, TerminalInputLabel(a), 1)
        checkRanges(root, graph, setOf(0 to 0, 0 to 1))
    }
}
