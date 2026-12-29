package correctness

import org.cfl_idr_with_gll.QueryPaths
import org.cfl_idr_with_gll.models.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QueryDenseTest {
    @Test
    fun denseAndSparseRowsPreserveSignedOrderAndAllDistinctEnds() {
        val pairs = buildList {
            for (end in 2048 downTo 0) add(Path(-1, end))
            for (end in listOf(0, 63, 64, 65, 2048)) add(Path(-1, end))
            for (end in 256 downTo 0) add(Path(17, end))
            for (end in 100 downTo 0) add(Path(18, end))
            add(Path(18, Int.MAX_VALUE))
            add(Path(18, Int.MIN_VALUE))
            for (end in 400 downTo 0) add(Path(19, end))
            add(Path(19, 1_000_000_000))
            add(Path(20, 0))
        }
        fun snapshot(input: List<Path<Int>>) = QueryPaths.Builder().apply {
            for (p in input) add(p.source, p.target)
        }.build()
        val left = snapshot(pairs)
        val expected = pairs.toSet()
        assertEquals(expected, left)
        assertEquals(expected.size, left.size)
        assertTrue(expected.all { it in left })
        val rows = left.groupBy({ it.source }, { it.target })
        for ((_, ends) in rows) assertEquals(ends.distinct().sorted(), ends)
        val right = pairs.filter { it.target % 2 == 0 }.reversed()
        assertEquals(right.toSet(), left.commonPaths(snapshot(right)))
        assertEquals(expected, left)
    }
}
