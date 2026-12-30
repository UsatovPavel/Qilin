package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.graph.parseDyckComponent
import org.cfl_idr_with_gll.models.SppfEdge
import org.cfl_idr_with_gll.terminal.DefaultTerminalFormat
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.rsm.symbol.Term

internal class BetaInput(
    val rawSize: Long,
    val calls: List<String>,
    val fields: List<String>,
    val graph: InputGraph<Int, TerminalInputLabel>
)

// Record distinct physical witnesses after expanding all origins. A mate
// can be emitted last, so no field edge can be discarded during the visit.
internal fun betaInput(visit: ((Int, ITerminal, Int) -> Unit) -> Unit): BetaInput {
    val edges = linkedSetOf<SppfEdge<Int>>()
    val vertices = HashSet<Int>()
    val rows = HashMap<Int, MutableList<SppfEdge<Int>>>()
    val labels = HashSet<String>()
    var standard = true
    visit { from, label, to ->
        val edge = SppfEdge(from, label, to)
        if (edges.add(edge)) {
            vertices.add(from)
            vertices.add(to)
            rows.getOrPut(from) { ArrayList() }.add(edge)
            val text = (label as? Term<*>)?.value as? String
            if (text == null || labels.add(text) && !canonical(text)) standard = false
        }
    }
    val rawSize = edges.size.toLong()
    if (!standard) {
        val raw = createGraphFromEdges(edges)
        val (calls, fields, graph) = parseDyckComponent(raw, DefaultTerminalFormat, CallBoundary.PARTIAL)
        return BetaInput(rawSize, calls, fields, graph)
    }

    // Match the raw InputGraph's vertex and per-source order. In particular
    // the field alphabet is ordered by the first occurrence of the second sign.
    val seen = HashSet<String>()
    val calls = mutableListOf<String>()
    val fields = mutableListOf<String>()
    val graph = InputGraph<Int, TerminalInputLabel>()
    for (from in vertices) {
        for (edge in rows[from].orEmpty()) {
            val label = edge.label.toString()
            if (label != "normal" && label != "reset") {
                val mate = DefaultTerminalFormat.matchingLabel(label)
                if (label[1] == 'b') {
                    if (mate !in labels) continue
                    if (seen.add(label) && mate in seen) fields.add(DefaultTerminalFormat.extractId(label))
                } else if (seen.add(label)) {
                    seen.add(mate)
                    calls.add(DefaultTerminalFormat.extractId(label))
                }
            }
            graph.addVertex(from)
            graph.addVertex(edge.to)
            graph.addEdge(from, TerminalInputLabel(edge.label), edge.to)
        }
    }
    return BetaInput(rawSize, calls, fields, graph)
}

private fun canonical(label: String) = label == "normal" || label == "reset" ||
    label.startsWith("op--") || label.startsWith("cp--") ||
    label.startsWith("ob--") || label.startsWith("cb--")
