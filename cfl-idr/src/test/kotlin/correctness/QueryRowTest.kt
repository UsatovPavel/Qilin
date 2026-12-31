package correctness

import org.cfl_idr_with_gll.ColumnHistory
import org.cfl_idr_with_gll.QueryPaths
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.sourcesByTarget
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QueryRowTest {
    private fun paths(ids: List<Int>) = QueryPaths.Builder().apply {
        for (id in ids.asReversed()) repeat(2) { add(1, id) }
    }.build()

    @Test
    fun intersectionsCompareOriginalIdsAcrossDifferentBases() {
        for (base in listOf(Int.MIN_VALUE, -70, 0, Int.MAX_VALUE - 320)) {
            val left = (0..192).filter { it % 5 != 3 }.map { base + it }
            val a = paths(left)
            assertEquals(left.map { Path(1, it) }, a.toList())
            assertFalse(Path(1, base + 3) in a)
            for (shift in listOf(0, 1, 63, 64, 65)) {
                val right = (0..191).filter { it % 7 != 2 }.map { base + shift + it }
                val b = paths(right)
                val expected = left.intersect(right.toSet()).map { Path(1, it) }
                assertEquals(expected, a.commonPaths(b).toList())
                assertEquals(expected, b.commonPaths(a).toList())
            }
        }
    }

    @Test
    fun signedExtremesDoNotWrapOrCreateHugeBitmaps() {
        val ends = listOf(Int.MIN_VALUE, -1, 0, Int.MAX_VALUE)
        val sparse = paths(ends)
        assertEquals(ends.map { Path(1, it) }, sparse.toList())
        val dense = paths((Int.MAX_VALUE - 128..Int.MAX_VALUE).toList())
        assertFalse(Path(1, Int.MIN_VALUE) in dense)
        assertTrue(Path(1, Int.MAX_VALUE) in dense)
        val expected = listOf(Path(1, Int.MAX_VALUE))
        assertEquals(expected, dense.commonPaths(sparse).toList())
        assertEquals(expected, sparse.commonPaths(dense).toList())
        assertEquals(expected, paths(listOf(Int.MAX_VALUE)).commonPaths(dense).toList())
    }

    @Test
    fun groupedHistorySurvivesFreshBuildsAndTransposition() {
        val history = ColumnHistory(193)
        repeat(193) { history.add(1, it) }
        val snapshot = history.build(mapOf(1 to listOf(2)))
        val index = mapOf(1 to 0, 2 to 1)
        val expected = (0..192).associateWith { setOf(1, 2) }
        assertEquals(expected, snapshot.sourcesByTarget())
        val ordinary = paths((0..192).toList()).withEquivalentStarts(mapOf(1 to listOf(2)))
        assertEquals(ordinary, snapshot)
        assertEquals(ordinary.sourceMasks(index), snapshot.sourceMasks(index))
        val fresh = ColumnHistory(193)
        fresh.add(1, 0)
        assertEquals(1, fresh.build().size)
        assertEquals(expected, snapshot.sourcesByTarget())
    }

    @Test
    fun mixedIntersectionsKeepOrderAndMembership() {
        val random = Random(208)
        repeat(100) {
            fun sample() = List(200) { random.nextInt(-150, 150) }.toSet().let {
                if (random.nextBoolean()) it + Int.MAX_VALUE else it
            }
            val left = sample()
            val right = sample()
            val result = paths(left.toList()).commonPaths(paths(right.toList()))
            val expected = left.intersect(right).sorted().map { Path(1, it) }
            assertEquals(expected, result.toList())
            assertEquals(expected.size, result.size)
            assertTrue(expected.all { it in result })
        }
    }
}
