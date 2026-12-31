package correctness

import org.cfl_idr_with_gll.ColumnHistory
import org.cfl_idr_with_gll.QueryPaths
import org.cfl_idr_with_gll.QueryRow
import org.cfl_idr_with_gll.models.Path
import org.cfl_idr_with_gll.sourcesByTarget
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class QueryHistoryTest {
    @Test
    fun identicalColumnsAddOnePrefixPerSource() {
        val history = ColumnHistory(256)
        repeat(64) { s ->
            repeat(256) { t -> history.add(s, t) }
            history.add(s, 0)
        }
        val paths = history.build()
        assertEquals(64 * 256, paths.size)
        assertTrue(Path(63, 255) in paths)
        assertEquals(64, history.prefixes)
    }

    @Test
    fun splitBranchesNeverMergeByCardinality() {
        val history = ColumnHistory(4)
        for (t in 1..3) history.add(-2, t)
        for (t in 1..2) history.add(4, t)
        for (t in 2..3) history.add(0, t)
        val paths = history.build(mapOf(0 to listOf(10), 6 to listOf(9)))
        assertEquals(9, paths.size)
        assertEquals(mapOf(1 to setOf(-2, 4), 2 to setOf(-2, 4, 0, 10), 3 to setOf(-2, 0, 10)), paths.sourcesByTarget())
        assertEquals(4, history.prefixes)
    }

    @Test
    fun snapshotsAndPhaseOrderAreIndependent() {
        val rnd = Random(292)
        repeat(128) {
            fun data() = (-10..7).flatMap { s -> List(rnd.nextInt(30)) { Path(s, rnd.nextInt(36)) } }
            fun grouped(pairs: List<Path<Int>>): QueryPaths {
                val h = ColumnHistory(36)
                for ((s, t) in pairs) h.add(s, t)
                return h.build()
            }
            val a = data()
            val b = data().reversed()
            val left = grouped(a)
            val right = grouped(b)
            val expected = a.toSet()
            assertEquals(expected, left)
            assertEquals(left, expected)
            assertEquals(expected.hashCode(), left.hashCode())
            assertEquals(expected.size, left.toList().size)
            assertEquals(expected.intersect(b.toSet()), left.commonPaths(right))
            assertEquals(expected.intersect(b.toSet()), right.commonPaths(left))
            assertEquals(expected, left.toSet())
        }
    }

    @Test
    fun emptyAndReopenedSources() {
        assertTrue(ColumnHistory(0).build().isEmpty())
        val history = ColumnHistory(3)
        history.add(1, 0)
        history.add(0, 1)
        assertFailsWith<IllegalStateException> { history.add(1, 2) }
        val ordinary = QueryPaths.Builder()
        ordinary.add(1, 0)
        ordinary.add(0, 1)
        ordinary.add(1, 2)
        assertEquals(3, ordinary.build().size)
    }

    @Test
    fun sizeDoesNotForceMaterialization() {
        var count = 0
        val paths = QueryPaths(2, lazy {
            count++
            mapOf(1 to QueryRow.sorted(intArrayOf(2, 3)))
        })
        assertEquals(2, paths.size)
        assertTrue(paths.isNotEmpty())
        assertEquals(0, count)
        assertTrue(Path(1, 2) in paths)
        assertEquals(listOf(Path(1, 2), Path(1, 3)), paths.toList())
        assertEquals(1, count)
    }

    @Test
    fun copiesAndClosedRowsCannotChangeTheSnapshot() {
        val history = ColumnHistory(5)
        history.add(0, 3)
        val copies = mutableListOf(8, 9)
        val paths = history.build(mapOf(0 to copies))
        copies.clear()
        assertFailsWith<IllegalStateException> { history.add(0, 4) }
        val fresh = ColumnHistory(5)
        fresh.add(0, 4)
        assertEquals(setOf(Path(0, 4)), fresh.build())
        assertEquals(setOf(Path(0, 3), Path(8, 3), Path(9, 3)), paths)
    }

    @Test
    fun sparseIdsUseOrdinaryRows() {
        val targets = setOf(Int.MIN_VALUE, 0, Int.MAX_VALUE)
        assertEquals(null, ColumnHistory.forTargets(targets))
        val builder = QueryPaths.Builder(ColumnHistory.forTargets(targets))
        for (t in targets) builder.add(0, t)
        assertEquals(targets.map { Path(0, it) }.toSet(), builder.build())
    }

    @Test
    fun copyGroupsUseOneHeadButKeepAllPhysicalIds() {
        val history = ColumnHistory(8)
        history.addGroup(7, emptyList())
        history.addGroup(7, listOf(0, 3, 5))
        history.addGroup(7, listOf(0, 3, 5))
        history.addGroup(7, listOf(4))
        history.addGroup(2, listOf(0, 3, 5))
        assertEquals(0, history.head(3))
        assertEquals(0, history.head(5))
        assertEquals(4, history.head(4))
        val answer = history.build(mapOf(7 to listOf(9)))
        assertEquals(11, answer.size)
        val all = setOf(7, 9, 2)
        assertEquals(mapOf(0 to all, 3 to all, 5 to all, 4 to setOf(7, 9)), answer.sourcesByTarget())
    }

    @Test
    fun groupsCanSplitAcrossPhases() {
        val a = ColumnHistory(8)
        val b = ColumnHistory(8)
        a.addGroup(1, listOf(7, 3, 0))
        a.addGroup(5, listOf(7, 3, 0))
        b.addGroup(5, listOf(0, 7))
        b.addGroup(1, listOf(3))
        assertEquals(7, a.head(0))
        assertEquals(0, b.head(7))
        val left = a.build()
        val right = b.build()
        assertEquals(setOf(Path(5, 0), Path(5, 7), Path(1, 3)), left.commonPaths(right))
    }
}
