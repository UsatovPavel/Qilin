package qilin.ucfs.idr

import org.cfl_idr_with_gll.getQueryMRWithPartialCalls
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

/** PAR checks the call boundaries in its grammar. Real call and field edges retain their labels. */
class PartialCallPar : ParSolver {
    override fun pointsTo(export: IdrExport): Map<Int, Set<Int>> {
        require(export.encoding == IdrExport.Encoding.VF) { "Partial calls require the ordinary VF export" }
        val graph = InputGraph<Int, TerminalInputLabel>()
        for (v in 0 until export.vertexCount) graph.addVertex(v)
        val labels = HashMap<String, TerminalInputLabel>()
        val transfer = StaticTransfer(export.pag)
        for ((from, to, original) in export.edges) {
            // An exceptional exit has no matching return edge in the shared throw channel.
            // Resume at the handler with a fresh call segment, keeping field brackets.
            val label = if (original == "normal" && export.pag.isCatch(from, to)) "reset"
                else transfer.label(from, original)
            graph.addEdge(from, labels.getOrPut(label) { TerminalInputLabel(Term(label)) }, to)
        }

        val objects = export.pag.graph.allocIds().toSet()
        val variables = export.pag.graph.varIds().toSet()
        val result = HashMap<Int, MutableSet<Int>>()
        for (path in getQueryMRWithPartialCalls(graph, objects, variables)) {
            val (variable, obj) = checkNotNull(export.pointsToFact(path.source, path.target))
            result.getOrPut(variable) { HashSet() }.add(obj)
        }
        return result
    }
}
