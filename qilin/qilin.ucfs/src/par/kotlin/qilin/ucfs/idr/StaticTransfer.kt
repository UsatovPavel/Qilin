package qilin.ucfs.idr

import qilin.core.pag.GlobalVarNode
import qilin.core.pag.LocalVarNode
import qilin.ucfs.graph.EdgeOrigin
import qilin.ucfs.graph.ImportedGraph
import soot.SootField

/** A read starts a new call segment. Keep the actual field vertex and the value flowing out of it. */
internal class StaticTransfer(private val pag: ImportedGraph) {
    // Resolve FakeMain from this graph even if a later analysis replaced the Soot scene.
    private val root = pag.edges.first { it.origin == EdgeOrigin.ROOT }
    private val fakeMain = (pag.nodes[root.dst] as LocalVarNode).method.declaringClass

    fun label(from: Int, original: String): String {
        if (original != "normal") return original
        val global = pag.nodes[from] as? GlobalVarNode ?: return original
        val field = global.variable as? SootField ?: return original
        // FakeMain.globalThrow is Qilin's exception channel, not an ordinary static read.
        return if (field.isStatic && field.declaringClass !== fakeMain) "reset" else original
    }
}
