package correctness

import org.cfl_idr_with_gll.innerParity
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InnerParityQueryTest {
    private val graph = InputGraph<Int, TerminalInputLabel>()

    private fun path(first: Int, vararg labels: String) {
        graph.addVertex(first)
        for ((i, label) in labels.withIndex()) {
            graph.addVertex(first + i + 1)
            graph.addEdge(first + i, TerminalInputLabel(Term(label)), first + i + 1)
        }
    }

    @Test
    fun emptyAndOddInteriors() {
        path(-7, "op--a", "cp--a", "op--b", "normal", "cb--x", "cp--b", "ob--x")
        assertEquals(mapOf("a" to 0, "b" to 1), innerParity(graph))
    }

    @Test
    fun allTargetsOfOneCallContribute() {
        path(0, "op--a", "normal", "cp--a")
        path(10, "op--a", "ob--x", "cp--a")
        assertNull(innerParity(graph)["a"])
    }

    @Test
    fun nestedCallCanChangeTheBit() {
        path(0, "op--a", "op--b", "cb--x", "cp--b", "cp--a", "ob--x")
        val facts = innerParity(graph)
        assertEquals(1, facts["b"])
        // A jump may conservatively admit both. It must not force even.
        assertEquals(1, facts["a"] ?: 1)
    }

    @Test
    fun boundariesAreNotBalancedInteriors() {
        path(0, "op--a", "normal", "cp--a")
        path(10, "op--a", "ob--x", "reset", "cp--a")
        path(20, "op--a", "ob--x", "pass", "cp--a")
        path(30, "op--b", "reset", "cp--b")
        path(40, "op--c", "cp--d")
        assertEquals(mapOf("a" to 0), innerParity(graph))
    }

    @Test
    fun exhaustedBudgetKeepsBothAlternatives() {
        path(0, "op--a", "normal", "normal", "normal", "cp--a")
        assertNull(innerParity(graph, 1)["a"])
        assertEquals(0, innerParity(graph, 16)["a"])
    }
}
