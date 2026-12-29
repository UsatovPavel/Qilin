package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.grammar.combinator.Grammar
import org.ucfs.grammar.combinator.regexp.*
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.assertEquals

class EntryFilterTest {
    private val grammar = object : Grammar() {
        val S by Nt().asStart()
        val left by Nt()
        val right by Nt()
        init {
            S /= left or right
            left /= Term("a")
            right /= Term("b")
        }
    }

    private fun graph() = InputGraph<Int, TerminalInputLabel>().apply {
        addStartVertex(0)
        addVertex(1)
        addEdge(0, TerminalInputLabel(Term("b")), 1)
    }

    @Test
    fun skipOnlyTheUnproductiveEntry() {
        val parser = DeltaGll<Int, TerminalInputLabel>(grammar.rsm)
        parser.update(graph(), DeltaGll.EntryFilter(grammar.left.nonterm.startState, emptySet()))
        val pairs = mutableSetOf<Pair<Int, Int>>()
        val support = mutableSetOf<String>()
        parser.visit({ u, v -> pairs.add(u to v) }) { _, label, _ -> support.add(label.toString()) }
        assertEquals(setOf(0 to 1), pairs)
        assertEquals(setOf("b"), support)
        assertEquals(3, parser.newCalls)
    }

    @Test
    fun changesAndTailModeSwitchesKeepCurrentWitnesses() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
        val g = graph()
        val a = TerminalInputLabel(Term("a"))
        val back = TerminalInputLabel(Term("back"))
        fun verify(active: Boolean, deferred: Boolean) {
            val support = mutableSetOf<String>()
            val pairs = mutableSetOf<Pair<Int, Int>>()
            val filter = DeltaGll.EntryFilter(grammar.left.nonterm.startState, if (active) setOf(0) else emptySet())
            session.parse(g, filter, { u, v -> pairs.add(u to v) }) { _, label, _ -> support.add(label.toString()) }
            assertEquals(setOf(0 to 1), pairs)
            assertEquals(if (active) setOf("a", "b") else setOf("b"), support)
            assertEquals(deferred, session.deferred)
        }
        verify(false, true)
        g.addEdge(0, a, 1)
        verify(true, true)
        g.addEdge(1, back, 0)
        verify(true, false)
        g.removeEdge(0, a, 1)
        verify(false, false)
        g.removeEdge(1, back, 0)
        verify(false, true)
        g.addEdge(0, a, 1)
        verify(true, true)
    }

    @Test
    fun opaqueAdjacencyIgnoresPhysicalFilter() {
        val parser = DeltaGll<Int, TerminalInputLabel>(grammar.rsm)
        val opaque = object : InputGraph<Int, TerminalInputLabel>() {
            override fun getEdges(from: Int) = graph().getEdges(from)
        }
        opaque.addStartVertex(0)
        opaque.addVertex(1)
        parser.update(opaque, DeltaGll.EntryFilter(grammar.right.nonterm.startState, emptySet()))
        val support = mutableSetOf<String>()
        parser.visit({ _, _ -> true }) { _, label, _ -> support.add(label.toString()) }
        assertEquals(setOf("b"), support)
    }
}
