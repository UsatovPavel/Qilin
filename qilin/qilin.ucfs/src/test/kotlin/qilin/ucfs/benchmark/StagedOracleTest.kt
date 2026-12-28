package qilin.ucfs.benchmark

import kotlin.test.Test
import kotlin.test.assertTrue
import qilin.pta.tools.StagedPTA
import qilin.ucfs.QilinSession

class StagedOracleTest {
    @Test
    fun selectxRunsBothStagesOfTheOracle() {
        CorePagTest.setUp()
        val program = "qilin.microben.core.array.MultiArraySimple"
        QilinSession.runSpark(program)
        val oracle = QilinSession.runPattern("s-2c") as StagedPTA
        for (stage in listOf(oracle.prePTA, oracle)) {
            assertTrue(stage.nakedReachableMethods.any { it.declaringClass.name == program && it.name == "main" })
        }
    }
}
