package qilin.ucfs.idr

import org.cfl_idr_with_gll.getQueryMRWithPartialCalls
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

/** PAR checks the call boundaries in its grammar. Real call and field edges retain their labels. */
class PartialCallPar : ParSolver {
    override fun pointsTo(export: IdrExport, transfers: FieldTransfers): Map<Int, Set<Int>> {
        require(export.encoding == IdrExport.Encoding.VF) { "Partial calls require the ordinary VF export" }
        val graph = InputGraph<Int, TerminalInputLabel>()
        for (v in 0 until export.vertexCount + transfers.helpers) graph.addVertex(v)
        val labels = HashMap<String, TerminalInputLabel>()
        val transfer = StaticTransfer(export.pag)
        for ((from, to, original) in export.edges) {
            val label = transfer.label(from, original)
            graph.addEdge(from, labels.getOrPut(label) { TerminalInputLabel(Term(label)) }, to)
        }

        for ((from, to, label) in transfers.edges) {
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
