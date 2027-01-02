package org.cfl_idr_with_gll.refinement

import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.models.SppfEdge
import org.cfl_idr_with_gll.grammar.dyckAlphaGrammarKParity
import org.cfl_idr_with_gll.grammar.dyckBetaGrammarKParity
import org.cfl_idr_with_gll.terminal.ITerminalFormat
import org.ucfs.parser.Gll
import org.ucfs.input.ILabel
import org.ucfs.input.InputGraph
import org.ucfs.parser.IncrementalForest
import org.ucfs.sppf.node.RangeSppfNode

/** Keep separate derivations for each grammar while following a single component down the recursion. */
internal class RefinementForests<V> {
	val calls = RefinementForest<V>(alpha = true)
	val fields = RefinementForest<V>(alpha = false)
}

internal class RefinementForest<V>(private val alpha: Boolean) {
	private var index: Lazy<IncrementalForest<V>>? = null

	// All vertices of the first graph were starts. Any new nontrivial range in a
	// subgraph must already occur in that forest. Index only on a second pass.
	fun <L : ILabel> parse(
		graph: InputGraph<V, L>,
		calls: List<String>,
		fields: List<String>,
		format: ITerminalFormat
	): PhaseEvidence<V> {
		val previous = index
		if (previous == null) {
			// This session owns the initial roots. Storing them in the graph hash
			// cache as well would retain the full forest after indexing it.
			val grammar = if (alpha) {
				dyckAlphaGrammarKParity(format, calls, fields, 1)
			} else {
				dyckBetaGrammarKParity(format, calls, fields, 1)
			}
			graph.vertices.forEach(graph::addStartVertex)
			val roots = Gll.gll(grammar.rsm, graph).parse()
			index = lazy(LazyThreadSafetyMode.NONE) { IncrementalForest(roots) }
			return PhaseEvidence.fromRoots(roots, null)
		}
		val present = HashSet<SppfEdge<V>>()
		for ((u, edges) in graph.edges) {
			for (edge in edges) {
				val label = edge.label.terminal ?: continue
				present.add(SppfEdge(u, label, edge.targetVertex))
			}
		}
		val forest = previous.value
		forest.update { u, label, v -> SppfEdge(u, label, v) in present }
		val edges = HashSet<SppfEdge<V>>()
		val ranges = forest.visit({ it.from != it.to }) { u, label, v -> edges.add(SppfEdge(u, label, v)) }
		return PhaseEvidence(ranges.mapTo(HashSet()) { Path(it.from, it.to) }, edges)
	}
}

internal class PhaseEvidence<V>(val paths: Set<Path<V>>, val edges: Set<SppfEdge<V>>) {
	companion object {
		fun <V> fromRoots(roots: Set<RangeSppfNode<V>>, target: Path<V>?): PhaseEvidence<V> {
			val paths = extractNonTrivialPaths(roots)
			val edges = if (target == null || target in paths) extractEdgesFromSppfResults(roots, target) else emptySet()
			return PhaseEvidence(paths, edges)
		}
	}
}
