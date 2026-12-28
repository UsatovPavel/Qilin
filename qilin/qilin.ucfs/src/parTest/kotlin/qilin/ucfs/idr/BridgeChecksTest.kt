package qilin.ucfs.idr

import kotlin.test.Test
import kotlin.test.assertEquals
import qilin.core.pag.AllocNode
import qilin.core.pag.LocalVarNode
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CutShortcutTest
import qilin.ucfs.graph.ImportedGraph
import soot.jimple.CastExpr

class BridgeChecksTest {
    @Test
    fun onlySuccessfulResultsOfTheBridgeAreNarrowed() {
        CutShortcutTest.setUp()
        val name = "qilin.ucfs.benchmark.csprogs.BridgeChecks"
        val pta = QilinSession.runSpark(name)
        val pag = ImportedGraph.build(pta)
        val raw = PartialCallPar().pointsTo(IdrExport.build(pta, pag))
        val answer = ReceiverTypes.filter(pag, raw)
        val bridge = pag.graph.varIds().filter {
            val n = pag.nodes[it]
            n is LocalVarNode && n.method.signature == "<$name\$G: int compareTo(java.lang.Object)>"
        }
        val expr = bridge.single { (pag.nodes[it] as LocalVarNode).variable is CastExpr }
        val copy = pag.edges.single { it.src == expr }.dst
        fun types(id: Int) = answer.getValue(id).mapTo(mutableSetOf()) { (pag.nodes[it] as AllocNode).type.toString() }
        val input = pag.edges.single { it.dst == expr }.src
        assertEquals(setOf("$name\$Child", "$name\$H"), types(input))
        assertEquals(setOf("$name\$Child"), types(expr))
        assertEquals(types(expr), types(copy))
        assertEquals(setOf(expr, copy), BridgeResults.bounds(pag).keys)
        assertEquals(raw.getValue(input), raw.getValue(expr))
        val mixed = pag.graph.varIds().filter {
            val n = pag.nodes[it] as? LocalVarNode
            n?.method?.name == "alternatives" && raw[it]?.size == 2
        }
        check(mixed.isNotEmpty())
        for (id in mixed) assertEquals(setOf("$name\$Child", "$name\$H"), types(id))

        val incompatible = raw.getValue(expr).single { it !in answer.getValue(expr) }
        val uncertain = AllocNode("unknown", pag.nodes[incompatible].type, null)
        val unknown = pag.nodes.size
        val withUnknown = ReceiverTypes.filterNodes(
            pag.nodes + uncertain, mapOf(expr to setOf(unknown, incompatible)), BridgeResults.bounds(pag)
        )
        assertEquals(setOf(unknown), withUnknown[expr])
    }
}
