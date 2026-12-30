package correctness

import org.cfl_idr_with_gll.ColumnHistory
import org.cfl_idr_with_gll.QueryPaths
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.sourcesByTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class QueryColumnJoinTest {
    @Test
    fun onlyPairsOfMatchingHistoriesShareAResult() {
        val a = ColumnHistory(7)
        val b = ColumnHistory(6)
        a.addGroup(1, listOf(4, 2, 1, 0))
        a.add(1, 6)
        a.addGroup(3, listOf(4, 2, 1, 0))
        a.add(5, 5)
        b.addGroup(3, listOf(1, 2))
        b.addGroup(3, listOf(4, 5))
        b.add(1, 0)
        b.addGroup(1, listOf(1, 2))
        val left = a.build()
        val right = b.build()
        val common = left.commonPaths(right)
        val answer = common.sourcesByTarget()
        assertEquals(mapOf(0 to setOf(1), 1 to setOf(1, 3), 2 to setOf(1, 3), 4 to setOf(3)), answer)
        assertSame(answer[1], answer[2])
        assertSame(answer[1], common.sourcesByTarget()[1])
        assertEquals(6, common.size)
        assertEquals(common, right.commonPaths(left))
        assertEquals(common, common.commonPaths(right))
        assertEquals(common, left.commonPaths(common))
    }

    @Test
    fun restoreRealObjectsBeforeComparingRanks() {
        val a = ColumnHistory(4)
        val b = ColumnHistory(4)
        a.addGroup(Int.MIN_VALUE, listOf(0, 3))
        b.addGroup(-5, listOf(3, 0))
        val left = a.build(mapOf(Int.MIN_VALUE to listOf(0, Int.MAX_VALUE)))
        val right = b.build(mapOf(-5 to listOf(Int.MAX_VALUE, 0)))
        val common = left.commonPaths(right)
        val expected = setOf(Path(0, 0), Path(0, 3), Path(Int.MAX_VALUE, 0), Path(Int.MAX_VALUE, 3))
        assertEquals(expected, common)
        assertEquals(expected.hashCode(), common.hashCode())
        assertEquals(expected, common.toSet())
        val expanded = common.withEquivalentStarts(mapOf(0 to listOf(1)))
        assertTrue(Path(1, 0) in expanded)
        val disjoint = ColumnHistory(4).apply { add(6, 0) }.build()
        assertTrue(disjoint.commonPaths(right).isEmpty())
        assertTrue(common.commonPaths(QueryPaths.Builder().build()).isEmpty())
    }
}
