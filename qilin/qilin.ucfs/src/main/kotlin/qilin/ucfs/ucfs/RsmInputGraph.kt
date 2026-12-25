package qilin.ucfs.ucfs

import qilin.ucfs.graph.TypedGraph
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel

/** Adapts the typed graph to the alphabet expected by an RSM design. */
object RsmInputGraph {
    fun starts(tg: TypedGraph, design: RSM_Provider.TypedDesign, vars: Collection<Int>): Collection<Int> =
        if (design.rootsFromVariables) vars
        else (0 until tg.vertexCount).filter { tg.isAlloc(it) }

    fun build(tg: TypedGraph, design: RSM_Provider.TypedDesign, starts: Collection<Int>): InputGraph<Int, TerminalInputLabel> {
        val g = InputGraph<Int, TerminalInputLabel>()
        for (v in 0 until tg.vertexCount) g.addVertex(v)
        for (e in tg.edges) {
            val (fwd, bwd) = when (e.kind) {
                TypedGraph.L.ASSIGN -> "assign" to "assign_r"
                TypedGraph.L.GATE -> "gate_${e.arg}" to "gate_r_${e.arg}"
                TypedGraph.L.ALLOC -> "alloc_${e.arg}" to "alloc_r_${e.arg}"
                TypedGraph.L.LOAD -> "load_${e.arg}" to "load_r_${e.arg}"
                TypedGraph.L.STORE -> "store_${e.arg}" to "store_r_${e.arg}"
            }
            g.addEdge(e.dst, design.label(fwd), e.src) // against value flow (PT side)
            g.addEdge(e.src, design.label(bwd), e.dst) // along value flow (FT side)
        }
        if (design.tagLoops) for (v in 0 until tg.tagOf.size) if (tg.tagOf[v] >= 0) g.addEdge(v, design.label("tag_${tg.tagOf[v]}"), v)
        for (v in starts) g.addStartVertex(v)
        return g
    }
}
