package qilin.ucfs.idr

import org.junit.Test
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.AliasChecks
import qilin.ucfs.benchmark.CutShortcutTest
import qilin.ucfs.graph.ImportedGraph
import java.util.ServiceLoader
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SharedReceiverTest {
    @Test
    fun parSeparatesCallsOnTheSameReceiver() {
        CutShortcutTest.setUp()
        val pta = QilinSession.runSpark("${CutShortcutTest.PKG}.SharedReceiver")
        val pag = ImportedGraph.build(pta)
        val graph = IdrExport.build(pta, pag, IdrExport.Encoding.DIRECT)
        val pointsTo = ServiceLoader.load(ParSolver::class.java).single().pointsTo(graph)
        val checks = AliasChecks.evaluate(pta, pag, pointsTo, CutShortcutTest.CHECK)
        assertEquals(2, checks.count { it.may })
        assertEquals(1, checks.count { !it.may })
        for (check in checks) assertTrue(check.holds, check.where)
    }
}
