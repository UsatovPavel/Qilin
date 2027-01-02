package org.cfl_idr_with_gll.refinement.fields

import org.cfl_idr_with_gll.QuerySummary
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel

/**
 * For physical PARTIAL k=1 with all interior targets, beta is a subset of
 * alpha's distinct edges. If a vertex vanishes along with just two edges,
 * a round trip through it accounts for both losses. No other edge touches it.
 * Unless it is a start or an accepted end, every visit can be erased without
 * changing call balance or field parity. All remaining witnesses survive.
 */
internal fun lostOnlyFieldLeaf(
    alpha: QuerySummary,
    beta: InputGraph<Int, TerminalInputLabel>,
    sources: Set<Int>,
    removed: Long
): Boolean {
    val graph = alpha.graph
    if (removed != 2L || graph.vertices.size != beta.vertices.size + 1) return false
    val leaf = graph.vertices.firstOrNull { it !in beta.vertices } ?: return false
    val back = graph.edges[leaf]?.singleOrNull() ?: return false
    val base = back.targetVertex
    if (base !in beta.vertices || base in sources || leaf in sources) return false
    val label = back.label.toString()
    if (!label.startsWith("ob--") && !label.startsWith("cb--")) return false
    val mate = DefaultTerminalFormat.matchingLabel(label)
    val paired = graph.edges[base].orEmpty().any { it.targetVertex == leaf && it.label.toString() == mate }
    return paired && !alpha.paths.hasEnd(leaf)
}
