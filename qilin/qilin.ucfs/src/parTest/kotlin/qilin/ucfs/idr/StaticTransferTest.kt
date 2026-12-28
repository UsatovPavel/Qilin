package qilin.ucfs.idr

import org.junit.Test
import qilin.core.pag.GlobalVarNode
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CorePagTest
import qilin.ucfs.graph.ImportedGraph
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import soot.SootField

class StaticTransferTest {
    @Test
    fun onlyRealStaticReadsStartSegments() {
        CorePagTest.setUp()
        val program = "qilin.microben.core.global.StaticLoad"
        val pta = QilinSession.runSpark(program)
        val pag = ImportedGraph.build(pta)
        val vf = IdrExport.build(pta, pag)
        val transfer = StaticTransfer(pag)
        val fields = pag.nodes.map { ((it as? GlobalVarNode)?.variable as? SootField)?.signature }
        val real = fields.indexOf("<$program: java.lang.Object a>")
        assertTrue(real >= 0, fields.toString())
        assertEquals("op--9", transfer.label(real, "op--9"))
        val reads = vf.edges.filter { transfer.label(it.src, it.label) == "reset" }
        assertTrue(reads.any { it.src == real })
        assertTrue(reads.all { it.label == "normal" && fields[it.src] != null })
        val result = PartialCallPar().pointsTo(vf)
        val objects = result.getValue(real)
        assertTrue(objects.isNotEmpty())
        for (read in reads.filter { it.src == real }) assertTrue(result.getValue(read.dst).containsAll(objects))
    }

    @Test
    fun retainExceptionChannelOfAnOlderExport() {
        CorePagTest.setUp()
        val pta = QilinSession.runSpark("qilin.microben.core.exception.SimpleException")
        val pag = ImportedGraph.build(pta)
        val fields = pag.nodes.map { ((it as? GlobalVarNode)?.variable as? SootField)?.signature }
        val exception = fields.indexOf("<FakeMain: java.lang.Exception globalThrow>")
        assertTrue(exception >= 0, fields.toString())
        QilinSession.runSpark("qilin.microben.core.global.StaticLoad")
        assertEquals("normal", StaticTransfer(pag).label(exception, "normal"))
    }
}
