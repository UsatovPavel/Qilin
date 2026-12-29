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

class TailEndsTest {
    private val grammar = object : Grammar() {
        val S by Nt().asStart()
        val P by Nt()
        val Q by Nt()
        val D by Nt()
        init {
            S /= P
            P /= Epsilon or D or Term("a") * P or Term("b") * Q or Term("c") * Q
            Q /= Term("q") * Q or Term("x") or D
            D /= Term("(") * D * Term(")") or Term("z")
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
    fun permutationsWithEdgesIntoStartsCanReuseNonDeferredCalls() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
        val arcs = listOf(Arc(0, "a", 1), Arc(0, "b", 2), Arc(1, "a", 0), Arc(2, "x", 3))
        compare(session, setOf(0), arcs.toSet(), false)
        assertTrue(session.newCalls > 0)
        compare(session, setOf(0), arcs.reversed().toSet(), false)
        assertEquals(0, session.newCalls)
    }

    @Test
    fun twoProofsAndARecursiveTailThatLosesItsOnlyBase() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
        val cycle = setOf(
            Arc(0, "a", 1), Arc(1, "b", 2), Arc(1, "c", 2), Arc(2, "q", 2),
            Arc(4, "b", 2), Arc(4, "(", 5), Arc(5, "z", 6), Arc(6, ")", 3)
        )
        val withBase = cycle + Arc(2, "x", 3)
        for (edges in listOf(cycle, withBase, cycle, withBase)) compare(session, setOf(0, 4), edges, true)
        compare(session, setOf(4), withBase, true)
        compare(session, setOf(0, 4), withBase + Arc(2, "x", 0), false)
        compare(session, setOf(0, 4), withBase, true)
    }

    @Test
    fun changingBranchesMatchFreshAnswersAndLabelledSupport() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
        val random = Random(5032)
        repeat(100) {
            val edges = List(28) {
                Arc(random.nextInt(8), "abcqx()z".random(random).toString(), random.nextInt(2, 8))
            }.toSet()
            compare(session, setOf(0, 1), edges, true)
            compare(session, setOf(1), edges.filterTo(mutableSetOf()) { random.nextBoolean() }, true)
        }
    }

    @Test
    fun sharedTailWithOneProductiveExitKeepsAllDistinctPrefixes() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
        val starts = (0..255).toSet()
        val path = buildSet {
            for (v in starts) add(Arc(v, "b", 300))
            for (v in 300..555) add(Arc(v, "q", v + 1))
            add(Arc(556, "q", 314))
            add(Arc(556, "x", 557))
        }
        compare(session, starts, path, true)
        compare(session, starts, path - Arc(556, "x", 557), true)
    }

    @Test
    fun unionsPreserveSparseAndDenseEnds() {
        val scratch = java.util.BitSet()
        val union = GllPositions()
        val seen = mutableSetOf<Int>()
        for (values in listOf(listOf(1), (0..800).toList(), listOf(500000), (500..5000).toList())) {
            val part = GllPositions()
            values.forEach(part::add)
            union.include(part, scratch)
            union.include(part, scratch)
            seen.addAll(values)
            val actual = mutableSetOf<Int>()
            union.each { actual.add(it) }
            assertEquals(seen, actual)
        }
    }

    @Test
    fun forksShareIdenticalSourceIdsUntilAnAdditionalCallerJoins() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
        val starts = (0..256).toSet()
        val fork = buildSet {
            for (v in 0..255) add(Arc(v, "b", 300))
            for (v in 301..556) {
                add(Arc(300, "q", v))
                add(Arc(v, "x", 600))
            }
            add(Arc(320, "x", 601))
            add(Arc(321, "x", 602))
            add(Arc(256, "c", 320))
        }
        compare(session, starts, fork, true)
        compare(session, starts, fork + Arc(256, "c", 321), true)
    }
}
