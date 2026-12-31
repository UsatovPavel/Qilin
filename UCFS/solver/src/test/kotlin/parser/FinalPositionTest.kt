package parser

import org.junit.jupiter.api.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.parser.Gll
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import kotlin.test.assertEquals

class FinalPositionTest {
    private fun entry(name: String, epsilon: Boolean = false): RsmState {
        val n = Nonterminal(name)
        return RsmState(n, isStart = true, isFinal = epsilon).also { n.startState = it }
    }

    private fun <V> parse(rule: RsmState, input: InputGraph<V, TerminalInputLabel>): Set<Pair<V, V>> {
        val root = entry("root")
        root.addEdge(rule.nonterminal, RsmState(root.nonterminal, isFinal = true))
        return Gll.gll(root, input, reachabilityOnly = true).parse()
            .map { it.inputRange!!.from to it.inputRange!!.to }.toSet()
    }

    @Test
    fun firstEqualStateWinsInBothArrivalOrders() {
        val s = entry("S")
        val leaf = RsmState(s.nonterminal, isFinal = true)
        val continuing = leaf.copy()
        continuing.addEdge(Term("next"), RsmState(s.nonterminal, isFinal = true))
        s.addEdge(Term("leaf"), leaf)
        s.addEdge(Term("continuing"), continuing)
        for (first in listOf("leaf", "continuing")) {
            val input = InputGraph<Int, TerminalInputLabel>()
            input.addStartVertex(0)
            input.addEdge(0, TerminalInputLabel(Term(first)), 1)
            val second = if (first == "leaf") "continuing" else "leaf"
            input.addEdge(0, TerminalInputLabel(Term(second)), 1)
            input.addEdge(1, TerminalInputLabel(Term("next")), 2)
            val expected = if (first == "leaf") setOf(0 to 1) else setOf(0 to 1, 0 to 2)
            assertEquals(expected, parse(s, input), first)
        }
    }

    @Test
    fun unusedIncompleteRuleIsNotRequired() {
        val s = entry("S", epsilon = true)
        val unused = RsmState(s.nonterminal)
        s.addEdge(Term("missing"), unused)
        unused.addEdge(Nonterminal("undefined"), RsmState(s.nonterminal, isFinal = true))
        val input = InputGraph<Int, TerminalInputLabel>()
        input.addStartVertex(0)
        assertEquals(setOf(0 to 0), parse(s, input))
    }

    @Test
    fun nullableRecursiveRuleRetainsNullAndOtherEndsForEachStart() {
        val s = entry("S", epsilon = true)
        val step = RsmState(s.nonterminal)
        val a = TerminalInputLabel(Term("a"))
        s.addEdge(Term("a"), step)
        step.addEdge(s.nonterminal, RsmState(s.nonterminal, isFinal = true))
        val input = InputGraph<Int?, TerminalInputLabel>()
        val vertices = listOf(null, 1, 2)
        for (v in vertices) {
            input.addStartVertex(v)
            repeat(2) { input.addEdge(v, a, vertices[(vertices.indexOf(v) + 1) % vertices.size]) }
        }
        val expected = vertices.flatMap { v -> vertices.map { w -> v to w } }.toSet()
        assertEquals(expected, parse(s, input))
    }
}
