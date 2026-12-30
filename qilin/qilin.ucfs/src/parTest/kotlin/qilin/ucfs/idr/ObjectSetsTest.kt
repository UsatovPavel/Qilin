package qilin.ucfs.idr

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ObjectSetsTest {
    @Test
    fun fullAndPartialRowsKeepDistinctObjectsAndOriginalKeys() {
        val pairs = sequenceOf(
            0 to 10, 1 to 10, 2 to 10, 3 to 10,
            1 to 11, 0 to 11, 1 to 11,
            1 to 12, 0 to 12, 2 to 12,
            4 to 12, 4 to 11, 4 to 10
        )
        val result = groupObjects(16, pairs)
        assertEquals(mapOf(0 to setOf(10,11,12), 1 to setOf(10,11,12),
            2 to setOf(10,12), 3 to setOf(10), 4 to setOf(10,11,12)), result)
        assertSame(result[0], result[1])
        assertSame(result[0], result[4])
        assertTrue(groupObjects(16, emptySequence()).isEmpty())
    }

    @Test
    fun equalHashesAreNotEqualAnswersAndSharingCannotLeakUpdates() {
        val result = groupObjects(16, sequenceOf(0 to 7, 1 to 8, 0 to 10, 1 to 9, 2 to 10, 2 to 7))
        val first = result.getValue(0)
        assertEquals(first.hashCode(), result.getValue(1).hashCode())
        assertNotSame(first, result[1])
        assertSame(first, result[2])
        assertFailsWith<UnsupportedOperationException> { (first as MutableSet<Int>).add(12) }
        val copy = first.toMutableSet()
        copy.remove(7)
        assertEquals(setOf(7,10), result[2])
        assertEquals(setOf(8,9), result[1])
    }

    @Test
    fun arbitraryDeliveryMatchesIndependentSets() {
        val random = Random(82)
        repeat(250) {
            val pairs = List(random.nextInt(501)) { random.nextInt(60) to random.nextInt(60,80) }
            val expected = pairs.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
            for (order in listOf(pairs, pairs.sortedBy { it.second })) {
                val result = groupObjects(80, order.asSequence())
                assertEquals(expected, result)
                val byContent = HashMap<Set<Int>, Set<Int>>()
                for (value in result.values) assertSame(byContent.getOrPut(value) { value }, value)
            }
        }
    }
}
