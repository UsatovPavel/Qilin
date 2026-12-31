package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.grammar.combinator.Grammar
import org.ucfs.grammar.combinator.regexp.*
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReturnOwnersTest {
    private val grammar = object : Grammar() {
        val S by Nt().asStart()
        val D by Nt()
        init {
            S /= D or D * Term("a") * S or D * Term("b") * S
            D /= Epsilon or Term("x") * D or Term("a") * D * Term("b") * D or Term("c") * D * Term("d") * D
        }
    }

    private fun graph(vararg edges: String) = InputGraph<Int, TerminalInputLabel>().apply {
        addStartVertex(0)
        for (arc in edges) {
            val (u, t, v) = arc.split(" ")
            addVertex(u.toInt())
            addVertex(v.toInt())
            addEdge(u.toInt(), TerminalInputLabel(Term(t)), v.toInt())
        }
    }

    private fun compare(session: DeltaGll.AllEnds<Int, TerminalInputLabel>, g: InputGraph<Int, TerminalInputLabel>) {
        val expected = mutableSetOf<Int>()
        val support = mutableSetOf<Triple<Int, String, Int>>()
        val ordinary = DeltaGll<Int, TerminalInputLabel>(grammar.rsm)
        ordinary.update(g)
        ordinary.visit({ u, v -> u != v && expected.add(v) }) { u, t, v -> support.add(Triple(u, t.toString(), v)) }
        val actual = mutableSetOf<Int>()
        val emitted = mutableSetOf<Triple<Int, String, Int>>()
        session.parse(g, { _, v -> actual.add(v) }) { u, t, v -> emitted.add(Triple(u, t.toString(), v)) }
        assertEquals(expected, actual)
        assertEquals(support, emitted)
    }

    @Test
    fun freeSignsAndBothTargetsOfOneCloseSurvive() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
        compare(session, graph("0 b 1", "1 a 2", "2 b 3", "2 b 4", "1 a 5", "5 x 6", "5 x 5"))
    }

    @Test
    fun nestedBridgeAndSharedHubGainAndLoseASecondReturn() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
        val fixed = arrayOf("0 a 1", "1 c 2", "2 x 3", "3 d 4", "4 b 5", "0 a 6", "6 x 7", "7 b 8")
        for (extra in listOf(emptyList(), listOf("4 x 9", "9 x 7"), emptyList(), listOf("4 x 7"))) {
            compare(session, graph(*fixed, *extra.toTypedArray()))
        }
    }

    @Test
    fun identifyOnlyTheLocalReturn() {
        val g = graph("0 a 1", "1 c 2", "2 x 3", "3 d 4", "4 b 5", "0 a 6", "6 b 7", "0 a 8")
        val d = grammar.rsm.nonterminalEdgesStorage.first().let {
            (it.symbol as org.ucfs.rsm.symbol.Nonterminal).startState
        }.nonterminalEdgesStorage.first().let {
            (it.symbol as org.ucfs.rsm.symbol.Nonterminal).startState
        }
        val afterOpen = d.terminalEdgesStorage.first { it.symbol == Term("a") }.destinationState
        val close = afterOpen.nonterminalEdgesStorage.first().destinationState
        val owners = ReturnOwners(g) { it }
        assertEquals(4, owners.only(d, close, 1))
        assertEquals(6, owners.only(d, close, 6))
        assertEquals(ReturnOwners.NONE, owners.only(d, close, 8))
        assertEquals(ReturnOwners.ALL, owners.only(d, close, 0))
        g.addEdge(4, TerminalInputLabel(Term("x")), 6)
        assertEquals(ReturnOwners.ALL, ReturnOwners(g) { it }.only(d, close, 1))
        assertTrue(d.isFinal)
    }
}
