package correctness.fields

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.getQueryMRWithPartialCalls
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StaticResetTest {
	private fun chain(vararg labels: String) = InputGraph<Int, TerminalInputLabel>().apply {
		for (i in 0..labels.size) addVertex(i)
		for ((i, label) in labels.withIndex()) addEdge(i, TerminalInputLabel(Term(label)), i + 1)
	}

	private fun checkPath(expected: Boolean, vararg labels: String) {
		val result = getQueryMRWithPartialCalls(chain(*labels), setOf(0), setOf(labels.size))
		assertEquals(expected, Path(0, labels.size) in result, labels.joinToString())
	}

	@Test
	fun pendingCallsCannotEscapeWithoutReset() {
		checkPath(false, "op--a", "cp--b")
		checkPath(true, "op--a", "cp--a")
		checkPath(true, "op--a", "reset", "cp--b")
		checkPath(false, "op--a", "reset", "op--c", "cp--b")
		checkPath(false, "op--a", "cp--b", "reset")
		checkPath(true, "op--a", "reset", "cp--b", "op--c", "reset", "cp--d")
	}

	@Test
	fun fieldParitySurvivesEverySegment() {
		checkPath(true, "ob--f", "reset", "cb--f")
		checkPath(true, "ob--f", "op--a", "reset", "cp--b", "cb--f")
		checkPath(true, "reset", "reset")
		// Supply both mates off the path so the component filter cannot decide this case.
		val graph = chain("ob--f", "op--a", "reset", "cp--b", "cb--g")
		graph.addVertex(6)
		graph.addEdge(6, TerminalInputLabel(Term("cb--f")), 6)
		graph.addEdge(6, TerminalInputLabel(Term("ob--g")), 6)
		fun accepts(alpha: Boolean) = Path(0, 5) in
			QueryPhase(setOf(0), setOf(5), alpha, CallBoundary.PARTIAL, null).parse(graph).paths
		assertTrue(accepts(true))
		assertTrue(!accepts(false))
	}

	@Test
	fun sharingAndRecursionKeepBothCallers() {
		val graph = chain("op--a", "reset", "cp--b")
		graph.addVertex(4)
		graph.addEdge(4, TerminalInputLabel(Term("op--c")), 1)
		graph.addEdge(2, TerminalInputLabel(Term("op--d")), 1)
		val result = getQueryMRWithPartialCalls(graph, setOf(0, 4), setOf(3))
		assertEquals(setOf(Path(0, 3), Path(4, 3)), result)
	}
}
