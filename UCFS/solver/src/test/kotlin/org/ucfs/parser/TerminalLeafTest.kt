package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private typealias LeafGraph = InputGraph<Int, TerminalInputLabel>

class TerminalLeafTest {
    private val atom = Nonterminal("A")
    private val end = RsmState(atom, isFinal = true)
    private val root = Nonterminal("wrapper")
    private val rule = Nonterminal("S")

    init {
        atom.startState = RsmState(atom, isStart = true)
        atom.startState.addEdge(Term("x"), end)
        atom.startState.addEdge(Term("y"), RsmState(atom, isFinal = true))
        rule.startState = RsmState(rule, isStart = true)
        val middle = RsmState(rule)
        val suffix = RsmState(rule)
        rule.startState.addEdge(Term("a"), middle)
        middle.addEdge(atom, suffix)
        suffix.addEdge(Term("b"), RsmState(rule, isFinal = true))
        root.startState = RsmState(root, isStart = true)
        root.startState.addEdge(rule, RsmState(root, isFinal = true))
    }

    private fun LeafGraph.link(u: Int, label: String, v: Int) {
        addVertex(u)
        addVertex(v)
        addEdge(u, TerminalInputLabel(Term(label)), v)
    }

    private val parser get() = DeltaGll<Int, TerminalInputLabel>(root.startState)
    private fun DeltaGll<Int, TerminalInputLabel>.witnesses(target: Int): List<String> {
        val result = mutableListOf<String>()
        visit({ _, v -> v == target }) { u, label, v -> result.add("$u $label $v") }
        return result.sorted()
    }

    @Test
    fun bothEmptyAndProductiveLeaveOnlyWrapperAndParent() {
        val g = LeafGraph()
        g.addStartVertex(0)
        g.link(0, "a", 1)
        g.link(0, "a", 2)
        g.link(1, "x", 3)
        g.link(3, "b", 4)
        val session = parser
        session.update(g)
        assertEquals(listOf("0 a 1", "1 x 3", "3 b 4"), session.witnesses(4))
        assertEquals(2, session.newCalls)
    }

    @Test
    fun lateCallerSharesLabelsButOnlyRequestedEndsContribute() {
        val g = LeafGraph()
        g.addStartVertex(0)
        g.link(0, "a", 1)
        g.link(1, "x", 2)
        g.link(1, "y", 2)
        g.link(1, "x", 3)
        g.link(2, "b", 4)
        g.link(3, "b", 5)
        val session = parser
        session.update(g)
        g.addStartVertex(6)
        g.link(6, "a", 1)
        session.update(g)
        assertEquals(listOf("0 a 1", "1 x 2", "1 y 2", "2 b 4", "2 b 4", "6 a 1"), session.witnesses(4))
        assertFailsWith<IllegalStateException> { session.visit({ _, _ -> true }) { _, l, _ -> if (l.toString() == "x") error("stop") } }
        assertEquals(listOf("0 a 1", "1 x 3", "3 b 5", "3 b 5", "6 a 1"), session.witnesses(5))
    }

    @Test
    fun missingThenRelabelledThenMissingAgain() {
        val g = LeafGraph()
        g.addStartVertex(0)
        g.link(0, "a", 1)
        g.link(2, "b", 3)
        val session = parser
        for (c in listOf(null, "x", "y", null)) {
            g.edges.remove(1)
            if (c != null) g.link(1, c, 2)
            session.update(g)
            assertEquals(if (c == null) emptyList() else listOf("0 a 1", "1 $c 2", "2 b 3"), session.witnesses(3))
        }
    }

    @Test
    fun acceptingEntryAndAcceptingStateWithContinuationAreNotLeaves() {
        atom.startState = RsmState(atom, isStart = true, isFinal = true)
        atom.startState.addEdge(Term("x"), end)
        end.addEdge(Term("z"), RsmState(atom, isFinal = true))
        val g = LeafGraph()
        g.addStartVertex(0)
        g.link(0, "a", 1)
        g.link(1, "b", 4)
        g.link(1, "x", 2)
        g.link(2, "z", 3)
        g.link(3, "b", 5)
        val session = parser
        session.update(g)
        assertEquals(listOf("0 a 1", "1 b 4"), session.witnesses(4))
        assertEquals(listOf("0 a 1", "1 x 2", "2 z 3", "3 b 5"), session.witnesses(5))
    }

    @Test
    fun acceptingDestinationWithFurtherTransitionsKeepsItsLongerPaths() {
        end.addEdge(Term("z"), RsmState(atom, isFinal = true))
        val g = LeafGraph()
        g.addStartVertex(0)
        g.link(0, "a", 1)
        g.link(1, "x", 2)
        g.link(2, "z", 3)
        g.link(3, "b", 4)
        val session = parser
        session.update(g)
        assertEquals(listOf("0 a 1", "1 x 2", "2 z 3", "3 b 4"), session.witnesses(4))
    }

    @Test
    fun recursionAndRepeatedDemandsKeepAllDerivations() {
        rule.startState.addEdge(rule, RsmState(rule, isFinal = true))
        val g = LeafGraph()
        g.addStartVertex(0)
        g.link(0, "a", 1)
        g.link(1, "x", 2)
        g.link(1, "x", 2)
        g.link(1, "y", 2)
        g.link(2, "b", 4)
        val session = parser
        session.update(g)
        repeat(2) {
            assertEquals(listOf("0 a 1", "1 x 2", "1 x 2", "1 y 2", "2 b 4"), session.witnesses(4))
        }
    }

    @Test
    fun changingOnlyTheContinuationRechecksLookahead() {
        val g = LeafGraph()
        g.addStartVertex(0)
        g.link(0, "a", 1)
        g.link(1, "x", 2)
        val session = parser
        for (connected in listOf(false, true, false)) {
            if (connected) g.link(2, "b", 3) else g.edges.remove(2)
            session.update(g)
            val roots = mutableSetOf<Pair<Int, Int>>()
            session.visit({ u, v -> roots.add(u to v) }) { _, _, _ -> }
            assertEquals(if (connected) setOf(0 to 3) else emptySet(), roots)
            assertEquals(if (connected) listOf("0 a 1", "1 x 2", "2 b 3") else emptyList(), session.witnesses(3))
        }
    }

    @Test
    fun denseSharedLeafOnlyEmitsTheSelectedSubsetOnce() {
        val g = LeafGraph()
        for (u in 0..15) {
            g.addStartVertex(u)
            g.link(u, "a", 16)
        }
        for (v in 17..220) {
            g.link(16, "x", v)
            g.link(v, "b", v + 204)
        }
        val session = parser
        session.update(g)
        val used = mutableListOf<Int>()
        session.visit({ _, v -> v % 2 == 0 }) { _, label, v -> if (label.toString() == "x") used.add(v) }
        assertEquals((18..220 step 2).toList(), used.sorted())
    }

    @Test
    fun opaqueAdjacencyStillUsesAnOrdinaryCall() {
        val g = object : LeafGraph() {}
        g.addStartVertex(0)
        g.link(0, "a", 1)
        g.link(1, "x", 2)
        g.link(2, "b", 3)
        val session = parser
        session.update(g)
        assertEquals(3, session.newCalls)
        assertEquals(listOf("0 a 1", "1 x 2", "2 b 3"), session.witnesses(3))
    }
}
