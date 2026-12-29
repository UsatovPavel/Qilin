package correctness

import org.cfl_idr_with_gll.QueryPaths
import org.cfl_idr_with_gll.models.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class QueryRowsTest {
    private fun snapshot(pairs: List<Path<Int>>, grouped: Boolean) = QueryPaths.Builder(grouped).apply {
        for (pair in pairs) add(pair.source, pair.target)
    }.build()

    private fun checkRows(pairs: List<Path<Int>>) {
        val expected = pairs.toSet()
        for (grouped in listOf(false, true)) {
            val result = snapshot(pairs, grouped)
            assertEquals(expected, result)
            assertEquals(expected.size, result.size)
            assertTrue(expected.all { it in result })
            val rows = result.groupBy({ it.source }, { it.target })
            for ((_, ends) in rows) assertEquals(ends.distinct().sorted(), ends)
            val second = pairs.reversed().take(pairs.size / 2)
            assertEquals(expected.intersect(second.toSet()), result.commonPaths(snapshot(second, grouped)))
        }
    }

    @Test
    fun finishEmptySingletonAndFinalRows() {
        checkRows(emptyList())
        checkRows(listOf(Path(0, 0)))
        val pairs = listOf(Path(1, 2), Path(1, 2), Path(0, 1), Path(0, -1), Path(Int.MIN_VALUE, 3))
        checkRows(pairs)
        checkRows(pairs.reversed())
    }

    @Test
    fun repeatedSourceAfterADifferentSourceRetainsBothBlocks() {
        val pairs = List(512) { Path(it % 3, it % 65) } + Path(1, Int.MAX_VALUE)
        checkRows(pairs)
        checkRows(listOf(Path(-2, 0), Path(-3, 5), Path(-2, 1), Path(-3, 5), Path(4, Int.MIN_VALUE)))
    }

    @Test
    fun completedSnapshotCannotBeChangedThroughTheBuilder() {
        val builder = QueryPaths.Builder(true)
        builder.add(0, 41)
        builder.add(1, 42)
        val original = builder.build()
        val snapshot = original.withEquivalentStarts(mapOf(0 to listOf(2)))
        assertFailsWith<IllegalStateException> { builder.build() }
        assertFailsWith<IllegalStateException> { builder.add(0, 111) }
        assertEquals(setOf(Path(0, 41), Path(1, 42)), original)
        assertEquals(setOf(Path(0, 41), Path(1, 42), Path(2, 41)), snapshot)
    }

    @Test
    fun finishedDenseRowCanReopenWithASignedEnd() {
        val pairs = buildList {
            for (end in 2048 downTo 0) add(Path(-1, end))
            for (end in 63..300) add(Path(10, end))
            add(Path(-1, Int.MIN_VALUE))
            add(Path(10, 64))
            add(Path(-1, 0))
            add(Path(11, 0))
        }
        checkRows(pairs)
    }
}
