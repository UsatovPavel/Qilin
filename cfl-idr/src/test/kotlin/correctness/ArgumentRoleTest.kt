package correctness

import org.cfl_idr_with_gll.ArgumentRoles
import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private typealias RoleInput = InputGraph<Int, TerminalInputLabel>

class ArgumentRoleTest {
    private fun RoleInput.arc(a: Int, label: String, b: Int) =
        addEdge(a, TerminalInputLabel(Term(label)), b)

    private fun input(bridge: String) = RoleInput().apply {
        for (v in 0..10) addVertex(v)
        arc(0, "normal", 2)
        arc(1, "normal", 2)
        arc(2, "op--313", 3)
        arc(2, "op--314", 3)
        arc(3, bridge, 4)
        arc(4, "cb--f", 5)
        arc(5, "cp--313", 6)
        arc(5, "cp--315", 6)
        arc(2, "op--313", 7)
        arc(2, "op--314", 7)
        arc(7, "cp--315", 8)
        arc(7, "cp--316", 8)
        arc(7, "reset", 9)
        arc(9, "cp--313", 10)
    }

    private fun edges(g: RoleInput) = buildSet {
        for (v in g.vertices) for (e in g.getEdges(v)) add("$v ${e.label} ${e.targetVertex}")
    }

    @Test
    fun onlyMergeFreeSignsAndRestoreAllOriginals() {
        for (dense in listOf(false, true)) {
            val input = input("ob--f")
            val roles = assertNotNull(ArgumentRoles.create(input, dense))
            assertEquals(2, roles.graph.getEdges(2).count { it.targetVertex == 3 })
            assertEquals(1, roles.graph.getEdges(2).count { it.targetVertex == 7 })
            assertEquals(1, roles.graph.getEdges(7).count { it.targetVertex == 8 })
            val physical = mutableSetOf<String>()
            val restore = roles.expand { from, label, to -> physical.add("$from $label $to") }
            for (v in roles.graph.vertices) for (e in roles.graph.getEdges(v)) {
                restore(v, e.label.terminal, e.targetVertex)
            }
            assertEquals(edges(input), physical)
        }
    }

    @Test
    fun checkEachRoundAgainstOriginalIncludingResetAndUnmatchedCalls() {
        val sources = setOf(0, 1)
        val targets = (2..10).toSet()
        fun phase() = QueryPhase(sources, targets, true, CallBoundary.PARTIAL, null)
        val session = phase()
        for (bridge in listOf("ob--f", "reset", "ob--f")) {
            val graph = input(bridge)
            val actual = session.round(graph)
            val expected = phase().parsePlain(graph)
            assertEquals(expected.paths, actual.paths)
            assertEquals(edges(expected.graph), edges(actual.graph))
        }
    }

    @Test
    fun skipOpaqueOrUnknownTransitions() {
        assertNull(ArgumentRoles.create(CallLoopInputGraph(), true))
        assertNull(ArgumentRoles.create(input("other"), true))
    }
}
