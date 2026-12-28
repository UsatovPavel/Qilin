package qilin.ucfs.benchmark

import kotlin.test.Test
import kotlin.test.assertTrue
import qilin.pta.PTAConfig
import qilin.pta.tools.StagedPTA
import qilin.pta.toolkits.selectx.O
import qilin.ucfs.QilinSession

class StagedOracleTest {
    @Test
    fun selectxRunsBothStagesOfTheOracle() {
        CorePagTest.setUp()
        val program = "qilin.microben.core.array.MultiArraySimple"
        QilinSession.runSpark(program)
        val oracle = QilinSession.runPattern("s-2c") as StagedPTA
        assertTrue(O.o2O.isEmpty())
        for (stage in listOf(oracle.prePTA, oracle)) {
            assertTrue(stage.nakedReachableMethods.any { it.declaringClass.name == program && it.name == "main" })
        }
    }

    @Test
    fun earlierOracleDoesNotDisableHeapMergingForSelectx() {
        CorePagTest.setUp()
        QilinSession.runSpark("qilin.microben.core.array.MultiArraySimple")
        val cfg = PTAConfig.v().ptaConfig
        val previous = cfg.mergeHeap
        try {
            cfg.mergeHeap = true
            QilinSession.runPattern("M-2c")
            assertTrue(cfg.mergeHeap)
            QilinSession.runPattern("s-2c")
            assertTrue(cfg.mergeHeap)
        } finally {
            cfg.mergeHeap = previous
        }
    }
}
