package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import kotlin.test.assertEquals

private typealias SinkGraph = InputGraph<Int, TerminalInputLabel>

class EpsilonSinkTest {
    private val wrapper = Nonterminal("root")
    private val parent = Nonterminal("P")
    private val child = Nonterminal("C")
    private val left = RsmState(parent)
    private val right = RsmState(parent)
    private val end = RsmState(parent, isFinal = true)

    init {
        child.startState = RsmState(child, isStart = true, isFinal = true)
        child.startState.addEdge(Term("n"), RsmState(child, isFinal = true))
        parent.startState = RsmState(parent, isStart = true)
        parent.startState.addEdge(Term("x"), left)
        parent.startState.addEdge(Term("y"), right)
        left.addEdge(child, end)
        right.addEdge(child, end)
        wrapper.startState = RsmState(wrapper, isStart = true)
        wrapper.startState.addEdge(parent, RsmState(wrapper, isFinal = true))
    }

    private val parser get() = DeltaGll<Int, TerminalInputLabel>(wrapper.startState)
    private fun SinkGraph.link(u: Int, label: String, v: Int) {
        addVertex(u)
        addVertex(v)
        addEdge(u, TerminalInputLabel(Term(label)), v)
    }
    private fun SinkGraph.seed() {
        addStartVertex(0)
        link(0, "x", 1)
        link(0, "y", 1)
    }
    private fun DeltaGll<Int, TerminalInputLabel>.check(target: Int, vararg expected: String) {
        val roots = mutableSetOf<Int>()
        val support = mutableListOf<String>()
        visit({ _, v -> v == target && roots.add(v) }) { u, t, v -> support.add("$u $t $v") }
        assertEquals(if (expected.isEmpty()) emptySet() else setOf(target), roots)
        assertEquals(expected.sorted(), support.sorted())
    }

    @Test
    fun bothPrefixesSurviveAndLoopRestoresTheOrdinaryCall() {
        val g = SinkGraph().apply { seed() }
        val session = parser
        session.update(g)
        session.check(1, "0 x 1", "0 y 1")
        assertEquals(2, session.newCalls)
        g.link(1, "n", 1)
        session.update(g)
        session.check(1, "0 x 1", "0 y 1", "1 n 1")
        g.link(1, "n", 2)
        session.update(g)
        session.check(2, "0 x 1", "0 y 1", "1 n 2")
        session.check(1, "0 x 1", "0 y 1", "1 n 1")
        g.edges.remove(1)
        session.update(g)
        session.check(2)
        session.check(1, "0 x 1", "0 y 1")
    }

    @Test
    fun nonAcceptingEntryCannotFinishAtTheSink() {
        child.startState = RsmState(child, isStart = true)
        child.startState.addEdge(Term("n"), RsmState(child, isFinal = true))
        val g = SinkGraph().apply { seed() }
        val session = parser
        session.update(g)
        session.check(1)
        g.link(1, "n", 2)
        session.update(g)
        session.check(2, "0 x 1", "0 y 1", "1 n 2")
    }

    @Test
    fun selectingOneStartAtTheSharedSinkDoesNotIncludeTheOtherPrefix() {
        val g = SinkGraph().apply { seed() }
        g.addStartVertex(2)
        g.link(2, "x", 1)
        val session = parser
        session.update(g)
        for (root in listOf(0, 2)) {
            val support = mutableListOf<String>()
            session.visit({ u, v -> u == root && v == 1 }) { u, t, v -> support.add("$u $t $v") }
            val expected = if (root == 0) listOf("0 x 1", "0 y 1") else listOf("2 x 1")
            assertEquals(expected, support.sorted())
        }
    }

    @Test
    fun recursiveParentsAndSelectiveDemand() {
        parent.startState.addEdge(parent, end)
        val g = SinkGraph().apply { seed(); link(0, "x", 2) }
        val session = parser
        session.update(g)
        session.check(2, "0 x 2")
        session.check(1, "0 x 1", "0 y 1")
        session.check(2, "0 x 2")
    }

    @Test
    fun opaqueAdjacencyAndNestedCallsAreNotShortcuts() {
        val session = parser
        session.update(object : SinkGraph() {}.apply { seed() })
        assertEquals(3, session.newCalls)
        session.check(1, "0 x 1", "0 y 1")
        val nested = Nonterminal("nested")
        nested.startState = RsmState(nested, isStart = true, isFinal = true)
        child.startState.addEdge(nested, RsmState(child, isFinal = true))
        val other = parser
        other.update(SinkGraph().apply { seed() })
        assertEquals(3, other.newCalls)
        other.check(1, "0 x 1", "0 y 1")
    }

    @Test
    fun consumingContinuationBecomesPossibleAfterUpdate() {
        val intermediate = RsmState(parent)
        val only = RsmState(parent)
        parent.startState = RsmState(parent, isStart = true)
        parent.startState.addEdge(Term("x"), only)
        only.addEdge(child, intermediate)
        intermediate.addEdge(Term("b"), end)
        val g = SinkGraph().apply { seed() }
        val session = parser
        session.update(g)
        session.check(1)
        g.link(1, "b", 2)
        session.update(g)
        session.check(2, "0 x 1", "1 b 2")
        g.edges.remove(1)
        session.update(g)
        session.check(2)
    }
}
