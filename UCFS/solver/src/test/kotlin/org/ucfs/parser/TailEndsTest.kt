package org.ucfs.parser

import org.junit.jupiter.api.Test
import org.ucfs.grammar.combinator.Grammar
import org.ucfs.grammar.combinator.regexp.*
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.parser.recognition.GllPositions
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

        val union = mutableSetOf<Int>()
        val edgesUsed = mutableSetOf<Arc>()
        val expand = session.parseUnion(input, { assertTrue(union.add(it)) }) { u, c, v ->
            edgesUsed.add(Arc(u, c.toString(), v))
        }
        assertEquals(deferred, expand != null)
        if (expand != null) {
            assertEquals(pairs.map { it.second }.toSet(), union)
            assertEquals(support, edgesUsed)
            val actual = mutableSetOf<Pair<Int, Int>>()
            expand { u, v -> assertTrue(actual.add(u to v)) }
            assertEquals(pairs, actual)
            session.parse(input, { _, _ -> }, { _, _, _ -> })
            kotlin.test.assertFailsWith<IllegalStateException> { expand { _, _ -> } }
        }
    }

    @Test
    fun callbacksCannotReplaceTheGraphDuringEnumeration() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
        val g = InputGraph<Int, TerminalInputLabel>()
        g.addStartVertex(0)
        g.addVertex(1)
        g.addEdge(0, TerminalInputLabel(Term("a")), 1)
        fun nested() = session.parse(InputGraph(), { _, _ -> }, { _, _, _ -> })
        var ends = 0
        val pairs = checkNotNull(session.parseUnion(g, {
            ends++
            kotlin.test.assertFailsWith<IllegalStateException> { nested() }
        }) { _, _, _ ->
            kotlin.test.assertFailsWith<IllegalStateException> { nested() }
        })
        assertEquals(1, ends)
        var count = 0
        pairs { _, _ ->
            count++
            kotlin.test.assertFailsWith<IllegalStateException> { nested() }
        }
        assertEquals(1, count)
        nested()
    }

    @Test
    fun distinctEndsKeepBothPrefixesAndExpireWithTheSession() {
        val session = DeltaGll.AllEnds<Int, TerminalInputLabel>(grammar.rsm)
        val input = InputGraph<Int, TerminalInputLabel>()
        for (v in 0..5) input.addVertex(v)
        for (v in listOf(0, 4)) input.addStartVertex(v)
        fun edge(a: Int, s: String, b: Int) = input.addEdge(a, TerminalInputLabel(Term(s)), b)
        edge(0, "b", 1)
        edge(4, "c", 1)
        edge(1, "q", 1)
        edge(1, "x", 2)
        edge(4, "a", 3)
        val ends = mutableListOf<Int>()
        val support = mutableSetOf<Arc>()
        val view = checkNotNull(session.parseUnion(input, { ends.add(it) }) { a, k, b ->
            support.add(Arc(a, k.toString(), b))
        })
        assertEquals(listOf(2, 3), ends.sorted())
        assertEquals(setOf(Arc(0,"b",1), Arc(4,"c",1), Arc(1,"q",1), Arc(1,"x",2), Arc(4,"a",3)), support)
        val pairs = mutableListOf<Pair<Int, Int>>()
        view { a, b -> pairs.add(a to b) }
        assertEquals(setOf(0 to 2, 4 to 2, 4 to 3), pairs.toSet())
        assertEquals(3, pairs.size)

        val next = checkNotNull(session.parseUnion(input, {}, { _, _, _ -> }))
        kotlin.test.assertFailsWith<IllegalStateException> { view { _, _ -> } }
        edge(1, "x", 0)
        kotlin.test.assertNull(session.parseUnion(input, { error("unsafe end") }, { _, _, _ -> error("unsafe support") }))
        kotlin.test.assertFailsWith<IllegalStateException> { next { _, _ -> } }
        val fallback = mutableSetOf<Pair<Int, Int>>()
        session.parse(input, { a, b -> fallback.add(a to b) }, { _, _, _ -> })
        assertTrue(4 to 0 in fallback)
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
