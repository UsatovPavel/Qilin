package qilin.ucfs.idr

import org.junit.Test
import qilin.core.pag.LocalVarNode
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CutShortcutTest
import qilin.ucfs.graph.ImportedGraph
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CaughtFieldTest {
    @Test
    fun catchDoesNotCloseTheThrowingCallInTheValueGraph() {
        CutShortcutTest.setUp()
        val pta = QilinSession.runSpark("qilin.ucfs.benchmark.csprogs.CaughtField")
        val pag = ImportedGraph.build(pta)
        val vf = IdrExport.build(pta, pag)
        val result = PartialCallPar().pointsTo(vf, FieldTransfers.build(pta, vf, vf.edges, true))
        fun local(name: String) = pag.nodes.indices.single {
            val node = pag.nodes[it] as? LocalVarNode
            node?.method?.name == "main" && node.variable.toString() == name
        }
        val value = result.getValue(local("value")).single()
        val store = vf.edges.single { it.label.startsWith("ob--") && (pag.nodes[it.src] as? LocalVarNode)?.method?.name == "write" }
        assertTrue(value in result.getValue(store.src))
        assertEquals(setOf(value), result[local("result")])
    }

    @Test
    fun aThrowAfterTheReadAlsoNeedsABroadTransfer() {
        CutShortcutTest.setUp()
        val pta = QilinSession.runSpark("qilin.ucfs.benchmark.csprogs.ThrownRead")
        val pag = ImportedGraph.build(pta)
        val vf = IdrExport.build(pta, pag)
        val result = PartialCallPar().pointsTo(vf, FieldTransfers.build(pta, vf, vf.edges, true))
        fun local(method: String, name: String) = pag.nodes.indices.single {
            val node = pag.nodes[it] as? LocalVarNode
            node?.method?.name == method && node.variable.toString() == name
        }
        val value = result.getValue(local("go", "value")).single()
        val read = vf.edges.single { it.label.startsWith("cb--") && (pag.nodes[it.src] as? LocalVarNode)?.method?.name == "read" }
        assertTrue(value in result.getValue(read.dst))
        assertEquals(setOf(value), result[local("main", "result")])
    }
}
