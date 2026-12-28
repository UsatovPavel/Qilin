package qilin.ucfs.idr

import org.cfl_idr_with_gll.getQueryMRWithPartialCalls
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

/** PAR checks the call boundaries in its grammar. Real call and field edges retain their labels. */
class PartialCallPar : ParSolver {
    override fun pointsTo(export: IdrExport): Map<Int, Set<Int>> {
        require(export.encoding == IdrExport.Encoding.VF) { "Partial calls require the ordinary VF export" }
        val objects = export.pag.graph.allocIds().toSet()
        val edges = FieldBases.expand(export.vertexCount, objects, export.edges)
        return solve(export, 2 * export.vertexCount, edges)
    }

    internal fun solve(export: IdrExport, count: Int, edges: List<IdrExport.IdrEdge>): Map<Int, Set<Int>> {
        val objects = export.pag.graph.allocIds().toSet()
        val graph = InputGraph<Int, TerminalInputLabel>()
        for (v in 0 until count) graph.addVertex(v)
        val labels = HashMap<String, TerminalInputLabel>()
        for ((from, to, label) in edges) {
            graph.addEdge(from, labels.getOrPut(label) { TerminalInputLabel(Term(label)) }, to)
        }

        val variables = export.pag.graph.varIds().toSet()
        val result = HashMap<Int, MutableSet<Int>>()
        for (path in getQueryMRWithPartialCalls(graph, objects, variables)) {
            val (variable, obj) = checkNotNull(export.pointsToFact(path.source, path.target))
            result.getOrPut(variable) { HashSet() }.add(obj)
        }
        return result
    }
}
