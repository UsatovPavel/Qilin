package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.grammar.combinator.Grammar
import org.ucfs.grammar.combinator.regexp.*
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.random.Random

class DeferredReturnsTest {
    private val grammar = object : Grammar() {
        val S by Nt().asStart()
        init {
            S /= Epsilon or Term("t") * S or Term("u") * S or
                (Term("[") * S * Term("]")) * S or (Term("{") * S * Term("}")) * S
        }
    }
    private data class Arc(val u: Int, val label: String, val v: Int)

    private fun compare(
        session: DeltaGll.AllEnds<Int, TerminalInputLabel>,
        starts: Set<Int>,
        edges: Set<Arc>,
        deferred: Boolean
    ) {
        val input = InputGraph<Int, TerminalInputLabel>()
        starts.forEach(input::addStartVertex)
        for ((u, label, v) in edges) {
            input.addVertex(u)
            input.addVertex(v)
            input.addEdge(u, TerminalInputLabel(Term(label)), v)
        }
        val original = DeltaGll<Int, TerminalInputLabel>(grammar.rsm)
        original.update(input)
        val pairs = mutableSetOf<Pair<Int, Int>>()
        val support = mutableSetOf<Arc>()
        original.visit({ u, v -> u != v && pairs.add(u to v) }) { u, c, v -> support.add(Arc(u, c.toString(), v)) }
        val got = mutableSetOf<Pair<Int, Int>>()
        val emitted = mutableSetOf<Arc>()
        session.parse(input, { u, v -> assertTrue(got.add(u to v)) }) { u, c, v -> emitted.add(Arc(u, c.toString(), v)) }
        assertEquals(pairs, got)
        assertEquals(support, emitted)
        assertEquals(deferred, session.deferred)
    }


    @Test
    fun changesToTheOnlyContinuationAndToTheRootSet() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm, deferReturns = true)
        val arcs = setOf(
            Arc(0, "t", 2), Arc(0, "u", 2), Arc(1, "[", 2),
            Arc(2, "t", 3), Arc(3, "u", 2), Arc(3, "{", 4), Arc(4, "}", 5),
            Arc(5, "t", 2), Arc(5, "}", 6)
        )
        val plain = arcs.filterTo(mutableSetOf()) { it.label in setOf("t", "u") }
        val nested = arcs + Arc(5, "]", 7)
        for (g in listOf(plain, arcs, nested, arcs, nested)) compare(session, setOf(0, 1), g, true)
        compare(session, setOf(1), nested, true)
        compare(session, setOf(0), nested + Arc(7, "t", 0), false)
        compare(session, setOf(0, 1), plain, true)
    }

    @Test
    fun differentialUpdatesOnRepeatedAndNestedCalls() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm, deferReturns = true)
        val rng = Random(31)
        repeat(80) {
            val edges = List(48) {
                Arc(rng.nextInt(14), "ttuu[]{}".random(rng).toString(), rng.nextInt(2, 14))
            }.toSet()
            compare(session, setOf(0, 1), edges, true)
            compare(session, setOf(1), edges.filterTo(mutableSetOf()) { rng.nextBoolean() }, true)
        }
    }
}
