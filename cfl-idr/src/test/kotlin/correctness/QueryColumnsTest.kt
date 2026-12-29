package correctness

import org.cfl_idr_with_gll.QueryPaths
import org.cfl_idr_with_gll.models.Path
import java.util.BitSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QueryColumnsTest {
    private fun paths(input: List<Path<Int>>) = QueryPaths.Builder(input.mapTo(linkedSetOf()) { it.source }).apply {
        for (pair in input) add(pair.source, pair.target)
    }.build()

    @Test
    fun identicalColumnsRetainEveryPhysicalPair() {
        val pairs = (0..63).flatMap { source -> (100..163).map { Path(source, it) } }
        val left = paths(pairs + pairs)
        val right = paths(pairs.reversed())
        val result = left.commonPaths(right)
        assertEquals(4096, result.size)
        assertEquals(pairs.toSet(), result.toSet())
        assertEquals(result, right.commonPaths(left))
    }

    @Test
    fun collisionsAndOneEqualOperandCannotMergeAnswers() {
        // Java BitSet folds the low and high 32 bits of each word into the same hash.
        assertEquals(BitSet().apply { set(0) }.hashCode(), BitSet().apply { set(32) }.hashCode())
        val ids = (0..64).map { Path(it, -1) }
        val left = paths(ids + listOf(Path(0, 1), Path(32, 2), Path(0, 3), Path(0, 4), Path(0, 5)))
        val right = paths(ids + listOf(Path(0, 1), Path(32, 2), Path(32, 3), Path(0, 4)))
        val result = left.commonPaths(right)
        val expected = (ids + listOf(Path(0, 1), Path(32, 2), Path(0, 4))).toSet()
        assertEquals(expected, result)
        assertEquals(expected.size, result.toList().size)
        assertTrue(Path(0, 3) in left)
        assertFalse(Path(0, 3) in result)
        assertFalse(Path(32, 1) in result)
    }

    @Test
    fun sameSlotInDifferentDomainsDoesNotImplyTheSameObject() {
        val left = paths(listOf(Path(Int.MIN_VALUE, -1), Path(7, -1), Path(8, 2)))
        val right = paths(listOf(Path(Int.MAX_VALUE, -1), Path(8, -1), Path(7, -1)))
        assertEquals(setOf(Path(7, -1)), left.commonPaths(right))
        assertEquals(setOf(Path(7, -1)), right.commonPaths(left))
        assertTrue(left.commonPaths(paths(emptyList())).isEmpty())
    }

    @Test
    fun differingStartGroupsAndSparseMasksUsePhysicalSources() {
        val all = (0..1024).toSet()
        val a = QueryPaths.Builder(all, mapOf(0 to listOf(1, 2)))
        val b = QueryPaths.Builder(all.reversed().toSet(), mapOf(2 to listOf(1)))
        a.add(0, -1)
        b.add(2, -1)
        for (i in 0..64) {
            a.add(i, -2)
            b.add(i, -3)
        }
        b.add(2, -2)
        a.add(0, -3)
        val left = a.build()
        val right = b.build()
        val common = left.commonPaths(right)
        val expected = left.toSet().intersect(right.toSet())
        assertEquals(7, expected.size)
        assertEquals(expected, common)
        assertEquals(expected, right.commonPaths(left))
        kotlin.test.assertFailsWith<IllegalStateException> { a.add(50, -1) }
        assertFalse(Path(50, -1) in left)
    }
}
