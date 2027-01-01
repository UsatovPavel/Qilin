package qilin.ucfs.idr

import org.junit.Test
import qilin.core.pag.AllocNode
import qilin.core.pag.GlobalVarNode
import qilin.core.pag.LocalVarNode
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CutShortcutTest
import qilin.ucfs.graph.ImportedGraph
import soot.SootField
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CurrentThreadTest {
    @Test
    fun childThreadReachesTheResultOfCurrentThread() {
        CutShortcutTest.setUp()
        val program = "qilin.ucfs.benchmark.csprogs.NestedThread"
        val child = "$program\$Child"
        val pta = QilinSession.runSpark(program)
        val pag = ImportedGraph.build(pta)
        val vf = IdrExport.build(pta, pag)
        val allocation = pag.nodes.indices.single {
            val node = pag.nodes[it] as? AllocNode
            node?.type?.toString() == child
        }
        fun slotOf(owner: String) = pag.nodes.indices.single {
            val field = (pag.nodes[it] as? GlobalVarNode)?.variable as? SootField
            field?.signature == "<$owner: java.lang.Thread currentThread>"
        }
        val slot = slotOf("FakeMain")
        val applicationField = slotOf(program)
        val target = vf.edges.single {
            val caller = (pag.nodes[it.dst] as? LocalVarNode)?.method
            caller?.declaringClass?.name == child && it.label.startsWith("cp--") &&
                (pag.nodes[it.src] as? LocalVarNode)?.method?.name == "currentThread"
        }.dst
        assertTrue(vf.edges.any {
            it.dst == slot && (pag.nodes[it.src] as? LocalVarNode)?.method?.name == "start0"
        })
        val result = PartialCallPar().pointsTo(vf)
        assertTrue(allocation in result.getValue(slot), "Missing write from start0")
        assertTrue(allocation in result[target].orEmpty(), "Missing return from currentThread")
        QilinSession.runSpark("qilin.ucfs.benchmark.csprogs.FieldAccess")
        val transfer = StaticTransfer(pag)
        assertEquals("reset", transfer.label(slot, "normal"))
        assertEquals("cp--3", transfer.label(slot, "cp--3"))
        assertEquals("reset", transfer.label(applicationField, "normal"))

        // A model without the synthetic slot must still handle application fields.
        val field = (pag.nodes[slot] as GlobalVarNode).variable as SootField
        val owner = field.declaringClass
        owner.removeField(field)
        try {
            assertEquals("reset", StaticTransfer(pag).label(applicationField, "normal"))
        } finally {
            owner.addField(field)
        }
    }
}
