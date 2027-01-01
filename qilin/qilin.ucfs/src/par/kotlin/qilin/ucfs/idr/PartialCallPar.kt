package qilin.ucfs.idr

import org.cfl_idr_with_gll.getQueryMRWithPartialCalls
import org.cfl_idr_with_gll.sourcesByTarget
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

        val helper = export.vertexCount + transfers.helpers
        val reduced = TransferStar.reduce(helper, transfers.edges)
        if (reduced !== transfers.edges) graph.addVertex(helper)
        for ((from, to, label) in reduced) {
            graph.addEdge(from, labels.getOrPut(label) { TerminalInputLabel(Term(label)) }, to)
        }

        val objects = export.pag.graph.allocIds().toSet()
        val variables = export.pag.graph.varIds().toSet()
        // In VF the query IDs already are allocation and variable IDs. Only the
        // final answer is inverted, before receiver and handler type checks.
        check(export.pag.graph.vertexCount == export.pag.nodes.size)
        return getQueryMRWithPartialCalls(graph, objects, variables).sourcesByTarget()
    }
}
