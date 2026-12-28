package qilin.ucfs.idr

import kotlin.test.Test
import kotlin.test.assertEquals
import qilin.core.pag.AllocNode
import qilin.core.pag.LocalVarNode
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CorePagTest
import qilin.ucfs.graph.ImportedGraph

class ArrayStoreTest {
    @Test
    fun rejectTheImpossibleStoreWithoutDroppingTheOtherUses() {
        CorePagTest.setUp()
        val name = "qilin.microben.core.array.ArrayElemTypeFiltering"
        val pta = QilinSession.runSpark(name)
        val pag = ImportedGraph.build(pta)
        val answers = PartialCallPar().pointsTo(IdrExport.build(pta, pag))
        fun classes(local: String): Set<String> {
            val id = pag.graph.varIds().single {
                val n = pag.nodes[it]
                n is LocalVarNode && n.method.declaringClass.name == name &&
                    n.method.name == "main" && n.variable.toString() == local
            }
            return answers.getValue(id).mapTo(mutableSetOf()) { (pag.nodes[it] as AllocNode).type.toString() }
        }
        val g = "$name\$G"
        val h = "$name\$H"
        assertEquals(setOf(h), classes("h"))
        assertEquals(setOf(g, h), classes("i2"))
        assertEquals(setOf(g), classes("i"))
    }
}
