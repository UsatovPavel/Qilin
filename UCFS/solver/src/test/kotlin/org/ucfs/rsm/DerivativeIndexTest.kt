package org.ucfs.rsm

import org.junit.jupiter.api.Test
import org.ucfs.grammar.combinator.regexp.*
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.assertEquals

class DerivativeIndexTest {
    @Test
    fun deepAlternativesCanInitializeAnRsmWithoutDependingOnJvmStackSize() {
        var rule: Regexp = Term(0)
        var hash = rule.hashCode()
        repeat(100_000) {
            val next = Term(it + 1)
            rule = Alternative(rule, next)
            hash = 31 * hash + next.hashCode()
        }
        assertEquals(false, rule.acceptEpsilon())
        assertEquals(true, (rule or Epsilon).acceptEpsilon())
        assertEquals(hash, rule.hashCode())
        val box = Nt(rule, "Large")
        box.buildRsmBox()
        assertEquals(100_001, box.nonterm.startState.terminalEdgesStorage.size)
    }

    @Test
    fun deepAlternativesPreserveTheDataClassHash() {
        var rule: Regexp = Term(1)
        var hash = rule.hashCode()
        repeat(100_000) {
            val next = Alternative(Term(it), Epsilon)
            rule = Alternative(rule, next)
            hash = 31 * hash + 31 * Term(it).hashCode() + Epsilon.hashCode()
        }
        assertEquals(hash, rule.hashCode())
    }

    @Test
    fun preserveShortCircuitAndCustomEpsilonTests() {
        val unexpected = object : DerivedSymbol {
            override fun acceptEpsilon(): Boolean = error("right operand evaluated after epsilon")
        }
        assertEquals(true, Alternative(Alternative(Empty, Epsilon), unexpected).acceptEpsilon())
    }

    @Test
    fun preserveDerivativeStructureAndOriginalAlphabetOrder() {
        val random = Random(501)
        val atoms = listOf(Epsilon, Empty, Term("a"), Term("b"), Term("c"), Nt())
        fun generate(depth: Int): Regexp {
            if (depth == 0) return atoms.random(random)
            val a = generate(depth - 1)
            return when (random.nextInt(3)) {
                0 -> a or generate(depth - 1)
                1 -> a * generate(depth - 1)
                else -> a.many
            }
        }
        repeat(400) {
            val root = generate(4)
            val order = root.getAlphabet()
            val index = DerivativeIndex(root)
            for (r in listOf(root) + order.map { root.derive(it) }) {
                val expected = order.map { it to r.derive(it) }.filter { it.second != Empty }
                assertEquals(expected, index.transitions(r))
            }
        }
    }

    @Test
    fun repeatedLabelsStillProduceBothAlternatives() {
        val a = Term("a")
        val b = Term("b")
        val rule = (a * b) or (b * a) or (a * a)
        val index = DerivativeIndex(rule)
        assertEquals(listOf(a to (b or a), b to a), index.transitions(rule))
        assertEquals(listOf(a to Epsilon, b to Epsilon), index.transitions(b or a))
    }

    @Test
    fun customDerivedSymbolsCanMatchLabelsOutsideTheirOwnAlphabet() {
        val b = Term("b")
        val a = object : DerivedSymbol {
            override fun derive(symbol: DerivedSymbol) = if (symbol == b) Epsilon else Empty
        }
        assertEquals(listOf(b to Epsilon), DerivativeIndex(a or b).transitions(a))
    }

    @Test
    fun customSymbolCanConsumeTheSurroundingAlphabetWithoutDeclaringItsOwn() {
        val wildcard = object : DerivedSymbol {
            override fun getAlphabet() = emptySet<DerivedSymbol>()
            override fun derive(symbol: DerivedSymbol) = Epsilon
        }
        val a = Term("a")
        val b = Term("b")
        val rule = wildcard or (a * b)
        assertEquals(listOf(a to (Epsilon or b), b to Epsilon), DerivativeIndex(rule).transitions(rule))
    }

    @Test
    fun longLeftAssociatedAlternationDoesNotCopyGrowingSets() {
        var root: Regexp = Empty
        for (i in 0 until 25_000) root = root or Term(i)
        val steps = DerivativeIndex(root).transitions(root)
        assertEquals(25_000, steps.size)
        assertEquals(Term(24_999) to Epsilon, steps.last())
    }
}
