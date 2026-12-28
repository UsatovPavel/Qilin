package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.input.ILabel
import org.ucfs.input.InputGraph
import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Nonterminal
import org.ucfs.rsm.symbol.Term
import kotlin.test.assertEquals

class SingleTerminalTest {
    private data class Label(private val token: ITerminal?) : ILabel {
        var reads = 0
        override val terminal: ITerminal? get() {
            reads++
            return token
        }
    }

    private val start = Nonterminal("root").let { wrapper ->
        val s = Nonterminal("S")
        s.startState = RsmState(s, isStart = true)
        val middle = RsmState(s)
        val other = RsmState(s)
        val end = RsmState(s, isFinal = true)
        s.startState.addEdge(Term("enter"), middle)
        s.startState.addEdge(Term("alternate"), other)
        middle.addEdge(Term("x"), end)
        other.addEdge(Term("y"), end)
        wrapper.startState = RsmState(wrapper, isStart = true)
        wrapper.startState.addEdge(s, RsmState(wrapper, isFinal = true))
        wrapper.startState
    }

    private fun graph(noise: Label, degree: Int): InputGraph<Int, Label> {
        val g = InputGraph<Int, Label>()
        for (u in 1..8) {
            g.addStartVertex(u)
            g.addEdge(u, Label(Term(if (u == 8) "alternate" else "enter")), 0)
        }
        g.addVertex(0)
        g.addVertex(10)
        g.addVertex(11)
        g.addEdge(0, Label(Term("x")), 10)
        g.addEdge(0, Label(Term("x")), 0)
        g.addEdge(0, Label(Term("x")), 10)
        g.addEdge(0, Label(Term("y")), 11)
        g.addEdge(0, Label(null), 11)
        repeat(degree - 5) { g.addEdge(0, noise, 0) }
        return g
    }

    private fun DeltaGll<Int, Label>.answer(): Pair<List<Pair<Int, Int>>, List<Triple<Int, String, Int>>> {
        val roots = mutableListOf<Pair<Int, Int>>()
        val support = mutableListOf<Triple<Int, String, Int>>()
        visit({ u, v -> roots.add(u to v) }) { u, t, v -> support.add(Triple(u, t.toString(), v)) }
        return roots to support
    }

    @Test
    fun repeatedSingleTerminalLookupsScanUnrelatedEdgesOncePerPass() {
        val noise = Label(Term("ignored"))
        val parser = DeltaGll<Int, Label>(start)
        parser.update(graph(noise, 64))
        val answer = parser.answer()
        assertEquals((1..7).flatMap { listOf(it to 0, it to 10) }.toSet() + (8 to 11), answer.first.toSet())
        assertEquals(59, noise.reads)
    }

    @Test
    fun preserveEdgeOrderAndDuplicateWitnessesAcrossUpdatesAndMissingLabels() {
        val parser = DeltaGll<Int, Label>(start)
        for (degree in listOf(64, 128, 63, 65)) {
            val actual = graph(Label(Term("ignored")), degree)
            val reference = graph(Label(Term("ignored")), 10)
            for (g in listOf(actual, reference)) {
                if (degree == 128) g.edges.getValue(0).removeAt(3)
                if (degree == 65) g.addEdge(0, Label(Term("x")), 11)
            }
            parser.update(actual)
            val fresh = DeltaGll<Int, Label>(start)
            fresh.update(reference)
            assertEquals(fresh.answer(), parser.answer())
        }
    }

    @Test
    fun doNotCacheComputedAdjacency() {
        val noise = Label(Term("ignored"))
        val delegate = graph(noise, 64)
        val hidden = object : InputGraph<Int, Label>() {
            override fun getEdges(from: Int) = delegate.getEdges(from)
        }
        delegate.vertices.forEach(hidden::addVertex)
        delegate.startVertices.forEach(hidden::addStartVertex)
        val parser = DeltaGll<Int, Label>(start)
        parser.update(hidden)
        assertEquals(59 * 8, noise.reads)
        assertEquals(15, parser.answer().first.size)
        delegate.edges.getValue(0).removeAt(3)
        parser.update(hidden)
        assertEquals(14, parser.answer().first.size)
    }
}
