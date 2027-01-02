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

class FieldTransferTest {
	private fun chain(vararg labels: String) = InputGraph<Int, TerminalInputLabel>().apply {
		for (i in 0..labels.size) addVertex(i)
		for ((i, label) in labels.withIndex()) addEdge(i, TerminalInputLabel(Term(label)), i + 1)
	}

	private fun checkPath(expected: Boolean, vararg labels: String) {
		val result = getQueryMRWithPartialCalls(chain(*labels), setOf(0), setOf(labels.size))
		assertEquals(expected, Path(0, labels.size) in result, labels.joinToString())
	}

	@Test
	fun transfersSeparateCallsOnlyAtTheBoundary() {
		checkPath(false, "op--8548", "normal", "cp--2437")
		checkPath(true, "op--8548", "pass", "cp--2437")
		checkPath(true, "op--8548", "put", "take", "cp--2437", "pass", "cp--11")
		checkPath(false, "op--8548", "cp--2437", "pass")
		checkPath(false, "pass", "op--8548", "cp--2437")
	}

	@Test
	fun fieldsCannotSpanTransfersEvenIfOverallParityIsEven() {
		for (alpha in listOf(true, false)) {
			fun accepts(vararg labels: String) = Path(0, labels.size) in
				QueryPhase(setOf(0), setOf(labels.size), alpha, CallBoundary.PARTIAL, null)
					.parse(chain(*labels)).paths
			assertEquals(true, accepts("ob--f", "reset", "cb--f", "pass"))
			assertEquals(false, accepts("ob--f", "pass", "cb--f"))
			assertEquals(false, accepts("ob--f", "put", "take", "cb--f"))
			// Each segment has even parity, but beta must still reject the unmatched fields.
			assertEquals(alpha, accepts("ob--f", "ob--g", "pass", "cb--g", "cb--f"))
		}
	}

	@Test
	fun transfersRequireBothAdjacentHalves() {
		checkPath(true, "pass", "put", "take", "pass")
		checkPath(false, "put")
		checkPath(false, "take")
		checkPath(false, "put", "normal", "take")
		checkPath(false, "take", "put")
	}

	private fun example(packed: Boolean) = InputGraph<Int, TerminalInputLabel>().apply {
		for (v in 0..12) addVertex(v)
		fun link(x: Int, label: String, y: Int) = addEdge(x, TerminalInputLabel(Term(label)), y)
		fun group(h: Int, writes: List<Int>, reads: List<Int>) {
			if (packed) {
				addVertex(h)
				for (x in writes) link(x, "put", h)
				for (y in reads) link(h, "take", y)
			} else {
				for (x in writes) for (y in reads) link(x, "pass", y)
			}
		}
		link(0, "op--8548", 2)
		link(1, "normal", 3)
		link(0, "ob--f", 4)
		link(4, "cb--g", 5) // alpha only, so beta removes the row from 5
		link(1, "ob--g", 6)
		link(6, "cb--f", 7)
		group(13, listOf(2, 5), listOf(8, 9))
		group(14, listOf(3, 5), listOf(9, 10))
		link(8, "cp--2437", 11)
		link(10, "normal", 12)
		link(8, "normal", 2)
	}

	private fun projected(graph: InputGraph<Int, TerminalInputLabel>) = buildSet {
		for (x in graph.vertices) for (edge in graph.getEdges(x)) {
			val y = edge.targetVertex
			when (val label = edge.label.toString()) {
				"put" -> for (next in graph.getEdges(y)) {
					assertEquals("take", next.label.toString())
					add("$x pass " + next.targetVertex)
				}
				"take" -> Unit
				else -> add("$x $label $y")
			}
		}
	}

	@Test
	fun overlappingGroupsKeepNonTargetSupportAndDropOnlyDeadRows() {
		val sources = setOf(0, 1)
		val targets = setOf(11, 12)
		val expected = setOf(Path(0, 11), Path(1, 12))
		val explicit = example(false)
		val packed = example(true)
		assertEquals(expected, getQueryMRWithPartialCalls(explicit, sources, targets))
		assertEquals(expected, getQueryMRWithPartialCalls(packed, sources, targets))
		fun phase(alpha: Boolean) = QueryPhase(sources, targets, alpha, CallBoundary.PARTIAL, null)
		val left = listOf(phase(true), phase(false))
		val right = listOf(phase(true), phase(false))
		var a = explicit
		var b = packed
		repeat(4) { step ->
			val i = step % 2
			val direct = left[i].parse(a)
			val grouped = right[i].parse(b)
			val fresh = phase(i == 0).parse(b)
			assertEquals(direct.paths, grouped.paths)
			assertEquals(fresh.paths, grouped.paths)
			a = direct.graph
			b = grouped.graph
			val support = projected(a)
			assertEquals(support, projected(b))
			assertEquals(support, projected(fresh.graph))
			assertEquals(step == 0, "5 pass 9" in support)
			assertEquals(true, "2 pass 9" in support && "3 pass 9" in support)
		}
	}

	@Test
	fun pendingCallsFinishTheCurrentFieldMaskBeforeTransfer() {
		checkPath(true, "ob--f", "op--a", "cb--f", "put", "take", "cp--b", "pass")
		checkPath(true, "ob--f", "op--a", "reset", "cb--f", "pass", "cp--b")
		checkPath(false, "ob--f", "op--a", "put", "take", "cb--f", "cp--b")
	}

	@Test
	fun sharedReadKeepsBothWritesUntilOneDisappears() {
		val phase = QueryPhase(setOf(0), setOf(6), true, CallBoundary.PARTIAL, null)
		for (writers in listOf(listOf(1, 2), listOf(2), emptyList())) {
			val graph = chain("op--a").apply {
				for (i in 2..6) addVertex(i)
				addEdge(0, TerminalInputLabel(Term("op--b")), 2)
				for (i in writers) addEdge(i, TerminalInputLabel(Term("put")), 3)
				addEdge(1, TerminalInputLabel(Term("put")), 4)
				addEdge(3, TerminalInputLabel(Term("take")), 5)
				addEdge(5, TerminalInputLabel(Term("cp--c")), 6)
			}
			val result = phase.round(graph)
			assertEquals(writers.isNotEmpty(), Path(0, 6) in result.paths)
			val support = result.graph
			for (i in 1..2) {
				assertEquals(i in writers, support.getEdges(i).any { it.targetVertex == 3 })
			}
			assertEquals(false, support.getEdges(1).any { it.targetVertex == 4 })
		}
	}
}
