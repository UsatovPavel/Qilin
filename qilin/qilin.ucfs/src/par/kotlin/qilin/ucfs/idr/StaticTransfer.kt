package qilin.ucfs.idr

import qilin.core.PTAScene
import qilin.core.pag.GlobalVarNode
import qilin.ucfs.graph.ImportedGraph
import soot.SootField

/** A read starts a new call segment. Keep the actual field vertex and the value flowing out of it. */
internal class StaticTransfer(private val pag: ImportedGraph) {
    private val fakeMain = PTAScene.v().fakeMainMethod.declaringClass

    fun label(from: Int, original: String): String {
        if (original != "normal") return original
        val global = pag.nodes[from] as? GlobalVarNode ?: return original
        val field = global.variable as? SootField ?: return original
        // FakeMain.globalThrow is Qilin's exception channel, not an ordinary static read.
        return if (field.isStatic && field.declaringClass !== fakeMain) "reset" else original
    }
}
