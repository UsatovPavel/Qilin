package qilin.ucfs.idr

import org.cfl_idr_with_gll.getQueryMRWithPartialCalls
import org.cfl_idr_with_gll.models.Path
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

/** PAR checks the call boundaries in its grammar. Real call and field edges retain their labels. */
class PartialCallPar : StreamingParSolver {
    override fun solve(export: IdrExport): ParFacts {
        require(export.encoding == IdrExport.Encoding.VF) { "Partial calls require the ordinary VF export" }
        val graph = InputGraph<Int, TerminalInputLabel>()
        for (v in 0 until export.vertexCount) graph.addVertex(v)
        val labels = HashMap<String, TerminalInputLabel>()
        val transfer = StaticTransfer(export.pag)
        for ((from, to, original) in export.edges) {
            val label = transfer.label(from, original)
            graph.addEdge(from, labels.getOrPut(label) { TerminalInputLabel(Term(label)) }, to)
        }

        val objects = export.pag.graph.allocIds().toSet()
        val variables = export.pag.graph.varIds().toSet()
        return facts(export, getQueryMRWithPartialCalls(graph, objects, variables))
    }

    internal fun facts(export: IdrExport, paths: Set<Path<Int>>): ParFacts {
        // The final set has unique (object, variable) pairs. VF only swaps their ids.
        return ParFacts { sink ->
            for (path in paths) {
                val (variable, obj) = checkNotNull(export.pointsToFact(path.source, path.target))
                sink.accept(variable, obj)
            }
        }
    }
}
