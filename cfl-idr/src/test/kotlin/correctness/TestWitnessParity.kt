package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.collectWitnessGraph
import org.cfl_idr_with_gll.extractEdgesFromSppfResults
import org.cfl_idr_with_gll.extractWitnessGraph
import org.cfl_idr_with_gll.grammar.dyckAlphaGrammarKParity
import org.cfl_idr_with_gll.grammar.dyckBetaGrammar
import org.cfl_idr_with_gll.grammar.dyckBetaGrammarKParity
import org.cfl_idr_with_gll.graph.parseDyckComponent
import org.cfl_idr_with_gll.models.SppfEdge
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.CallLoopInputGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.parser.Gll
import org.ucfs.rsm.symbol.Term
import java.util.BitSet
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

internal typealias Graph = InputGraph<Int, TerminalInputLabel>

internal fun checkWitnessPhase(
	input: Graph, starts: Set<Int>, alpha: Boolean, boundary: CallBoundary, selectEnd: (Int) -> Boolean = { true }
): Pair<Graph, Set<Pair<Int, Int>>> {
	val format = DefaultTerminalFormat
	val (calls, fields, graph) = parseDyckComponent(input, format, boundary)
	starts.filter { it in graph.vertices }.forEach(graph::addStartVertex)
	val grammar = when {
		alpha -> dyckAlphaGrammarKParity(format, calls, fields, 1, boundary)
		boundary == CallBoundary.BALANCED -> dyckBetaGrammarKParity(format, calls, fields, 1)
		else -> dyckBetaGrammar(format, calls, fields)
	}
	val rsm = grammar.rsm
	val full = Gll.gll(rsm, graph).parse()
	val selected = full.filterTo(HashSet()) { selectEnd(it.inputRange!!.to) }
	val roots = HashSet<Pair<Int, Int>>()
	val terminals = HashSet<SppfEdge<Int>>()
	val actual = collectWitnessGraph(graph) { emit ->
		Gll.visitWitnesses(rsm, graph, { from, to ->
			roots.add(from to to)
			from != to && selectEnd(to)
		}) { from, label, to ->
			terminals.add(SppfEdge(from, label, to))
			emit(from, label, to)
		}
	}
	assertEquals(full.map { it.inputRange!!.let { r -> r.from to r.to } }.toSet(), roots)
	assertEquals(extractEdgesFromSppfResults(selected), terminals)
	val expected = extractWitnessGraph(selected, graph)
	assertEquals(expected.vertices, actual.vertices)
	assertEquals(expected.edges.mapValues { it.value.toSet() }, actual.edges.mapValues { it.value.toSet() })
	if (expected is CallLoopInputGraph) {
		check(actual is CallLoopInputGraph)
		for (v in expected.vertices) for (open in listOf(false, true)) {
			assertEquals(expected.callSites(v, open), actual.callSites(v, open))
		}
	}
	return actual to roots
}

class TestWitnessParity {
	@Test
	fun cyclesAndSharedAlternatives() {
		val random = Random(107)
		val labels = listOf("normal", "op--1", "cp--1", "op--2", "cp--2", "ob--3", "cb--3")
		repeat(36) { case ->
			val g: Graph = if (case % 2 == 0) CallLoopInputGraph() else InputGraph()
			fun edge(a: Int, label: String, b: Int) {
				g.addVertex(a)
				g.addVertex(b)
				g.addEdge(a, TerminalInputLabel(Term(label)), b)
			}
			edge(0, "normal", 3)
			edge(0, "op--1", 1)
			edge(1, "op--1", 1)
			edge(1, "normal", 2)
			edge(2, "cp--1", 3)
			edge(4, "normal", 1)
			if (g is CallLoopInputGraph) {
				g.addCallLoops(1, true, BitSet().apply { set(1) })
				g.addCallLoops(2, false, BitSet().apply { set(1) })
			}
			repeat(9) { edge(random.nextInt(6), labels.random(random), random.nextInt(6)) }
			for (alpha in listOf(true, false)) {
				checkWitnessPhase(g, setOf(0, 4), alpha, CallBoundary.values()[case % 3]) {
					case % 4 < 2 || it == 3
				}
			}
		}
	}
}
