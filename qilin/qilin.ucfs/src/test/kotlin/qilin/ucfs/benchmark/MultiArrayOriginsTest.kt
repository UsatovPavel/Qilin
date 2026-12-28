package qilin.ucfs.benchmark

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import qilin.ucfs.QilinSession
import qilin.ucfs.idr.MultiArrayOrigins

class MultiArrayOriginsTest {
    @Test
    fun eachLevelMatchesItsOwnLocalAndAllocationAcrossPags() {
        CorePagTest.setUp()
        for (program in listOf("MultiArraySimple", "MultiArrayComplex")) {
            val spark = QilinSession.runSpark("qilin.microben.core.array.$program")
            val original = MultiArrayOrigins(spark)
            val oracle = QilinSession.runPattern("s-2c")
            val second = MultiArrayOrigins(oracle)
            val forward = original.match(second)
            val backward = second.match(original)
            assertEquals(3, forward.size)
            assertEquals(3, backward.size)
            for ((x, y) in forward) {
                assertNotSame(x, y)
                assertSame(x, backward[y])
                assertEquals(spark.pag.findValNode(x).type, oracle.pag.findValNode(y).type)
                assertEquals(spark.pag.findAllocNode(x).type, oracle.pag.findAllocNode(y).type)
            }
            val other = QilinSession.runSpark("qilin.microben.core.array." +
                if (program == "MultiArraySimple") "MultiArrayComplex" else "MultiArraySimple")
            assertTrue(original.match(MultiArrayOrigins(other)).isEmpty())
        }
    }
}
