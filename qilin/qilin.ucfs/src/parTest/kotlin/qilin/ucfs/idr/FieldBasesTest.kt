package qilin.ucfs.idr

import org.cfl_idr_with_gll.getQueryMRWithPartialCalls
import org.junit.Test
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import qilin.ucfs.idr.IdrExport.IdrEdge as E
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FieldBasesTest {
    private val objects = setOf(0, 1, 2)
    private fun paths(edges: List<E>): Set<Pair<Int, Int>> {
        val n = 16
        val expanded = FieldBases.expand(n, objects, edges)
        assertTrue(expanded.containsAll(edges))
        assertTrue(expanded.none { it.dst in objects })
        val graph = InputGraph<Int, TerminalInputLabel>()
        for (i in 0 until 2 * n) graph.addVertex(i)
        for ((u, v, label) in expanded) graph.addEdge(u, TerminalInputLabel(Term(label)), v)
        val ends = (0 until n).toSet() - objects
        return getQueryMRWithPartialCalls(graph, objects, ends).mapTo(HashSet()) {
            assertTrue(it.source in objects && it.target in ends)
            it.source to it.target
        }
    }

    private val bindings = listOf(E(0, 3, "normal"), E(1, 4, "normal"), E(2, 5, "normal"))

    @Test
    fun twoReceiversOfOneAllocation() {
        val result = paths(bindings + listOf(
            E(4, 6, "op--9"), E(6, 7, "normal"), E(3, 7, "ob--1"),
            E(4, 8, "op--12"), E(8, 9, "normal"), E(9, 10, "cb--1"), E(10, 11, "normal"),
            E(5, 12, "op--9"), E(12, 13, "cb--1"), E(9, 14, "cb--2")
        ))
        assertTrue(0 to 10 in result && 0 to 11 in result)
        assertFalse(0 to 13 in result || 0 to 14 in result)
    }

    @Test
    fun multipleBindingsAndRecursiveAssignment() {
        val result = paths(bindings + listOf(
            E(1, 6, "normal"), E(4, 7, "op--33"), E(7, 7, "op--33"),
            E(3, 7, "ob--0"), E(6, 8, "cb--0")
        ))
        assertTrue(0 to 8 in result)
    }

    @Test
    fun nestedFieldUsesTheReverseFieldFamily() {
        val result = paths(bindings + listOf(
            E(4, 5, "ob--2"), E(5, 6, "cb--2"), E(3, 6, "ob--1"),
            E(4, 7, "cb--1"), E(5, 8, "cb--3"), E(3, 8, "ob--4"), E(4, 9, "cb--4")
        ))
        assertTrue(0 to 7 in result)
        assertFalse(0 to 9 in result)
    }

    @Test
    fun invertedReturnMustMatchTheNextCallSite() {
        val result = paths(bindings + listOf(
            E(4, 6, "cp--1"), E(3, 6, "ob--0"),
            E(4, 7, "cp--2"), E(7, 8, "cb--0"),
            E(4, 9, "cp--1"), E(9, 10, "cb--0")
        ))
        assertFalse(0 to 8 in result)
        assertTrue(0 to 10 in result)
    }
}
