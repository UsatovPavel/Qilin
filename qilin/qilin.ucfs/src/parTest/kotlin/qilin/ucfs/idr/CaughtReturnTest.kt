package qilin.ucfs.idr

import org.junit.Test
import qilin.core.pag.AllocNode
import qilin.core.pag.GlobalVarNode
import qilin.core.pag.LocalVarNode
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CutShortcutTest
import qilin.ucfs.graph.ImportedGraph
import soot.SootField
import soot.jimple.IdentityStmt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CaughtReturnTest {
    private fun export(name: String): IdrExport {
        CutShortcutTest.setUp()
        val pta = QilinSession.runSpark("${CutShortcutTest.PKG}.$name")
        return IdrExport.build(pta, ImportedGraph.build(pta))
    }

    @Test
    fun returnsTheThrownObjectEvenAfterASceneChange() {
        val vf = export("CaughtReturn")
        val nodes = vf.pag.nodes
        val original = nodes.indices.single {
            val node = nodes[it]
            node is AllocNode && node.method?.name == "main" && node.type.toString() == "java.lang.RuntimeException"
        }
        fun local(name: String) = nodes.indices.single {
            val node = nodes[it]
            node is LocalVarNode && node.method.declaringClass.shortName == "CaughtReturn" && node.variable.toString() == name
        }
        val caught = local("caught")
        val result = local("result")
        val read = vf.edges.single { it.dst == caught }
        assertEquals("normal", read.label)
        export("FieldAccess")
        val answer = PartialCallPar().pointsTo(vf)
        assertTrue(original in answer[caught].orEmpty(), "handler lost original")
        assertTrue(original in answer[result].orEmpty(), "return lost original")
        assertEquals("normal", read.label)
    }

    @Test
    fun aSharedHandlerHasOneCatchEdgeAndTheUserFieldHasNone() {
        val vf = export("SharedHandler")
        val pag = vf.pag
        val reads = vf.edges.filter { pag.isCatch(it.src, it.dst) }
        val handler = reads.single { (pag.nodes[it.dst] as LocalVarNode).method.name == "relay" }
        val caught = pag.nodes[handler.dst] as LocalVarNode
        assertEquals(2, caught.method.activeBody.traps.count {
            (it.handlerUnit as? IdentityStmt)?.leftOp === caught.variable
        })
        val namesakes = pag.nodes.indices.filter {
            ((pag.nodes[it] as? GlobalVarNode)?.variable as? SootField)?.name == "globalThrow"
        }
        val user = namesakes.single { it != handler.src }
        assertTrue(vf.edges.any { it.src == user })
        assertTrue(reads.none { it.src == user })
        assertTrue(vf.edges.filter { it.src == handler.src }.all { it.label == "normal" })
        val answer = PartialCallPar().pointsTo(vf)
        val typed = ReceiverTypes.filter(pag, answer)
        for ((name, type) in listOf("first" to "IllegalArgumentException", "second" to "IllegalStateException")) {
            val obj = pag.nodes.indices.single {
                val n = pag.nodes[it]
                n is AllocNode && n.method?.name == "main" && n.type.toString() == "java.lang.$type"
            }
            val result = pag.nodes.indices.single {
                val n = pag.nodes[it]
                n is LocalVarNode && n.method.name == "main" && n.variable.toString() == name
            }
            for (facts in listOf(answer, typed)) {
                assertTrue(obj in facts.getValue(handler.dst))
                assertTrue(obj in facts.getValue(result))
            }
        }
    }
}
