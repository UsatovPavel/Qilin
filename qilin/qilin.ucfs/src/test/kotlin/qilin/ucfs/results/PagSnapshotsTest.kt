package qilin.ucfs.results

import org.junit.Test
import qilin.core.sets.DoublePointsToSet
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import java.util.BitSet

class PagSnapshotsTest {
    private val row = (1..40).toSet()
    private val cache = PagSnapshots()
    private val calls = mutableListOf<Int>()

    private fun install(objects: Set<Int>, target: DoublePointsToSet = DoublePointsToSet(),
                        snapshots: PagSnapshots = cache): DoublePointsToSet {
        snapshots.install(target, objects) { calls.add(it); it + 100 }
        assertTrue(target.newSet.isEmpty)
        return target
    }

    @Test
    fun identicalContentsParameterizeOnlyTheFirstRowAndNeverShareWrites() {
        val first = install(row)
        assertEquals(row.toList(), calls)
        val second = install(row.reversed().toSet())
        assertEquals(first.oldSet.iterator().asSequence().toList(), second.oldSet.iterator().asSequence().toList())
        first.add(999)
        first.flushNew()
        second.clear()
        val third = install(row)
        assertEquals((101..140).toList(), third.oldSet.iterator().asSequence().toList())
        assertEquals(41, first.size())
        assertEquals(row.toList(), calls)
    }

    @Test
    fun equalHashDoesNotImplyEqualContent() {
        val a = row - 1
        val b = row - 33
        fun hash(ids: Set<Int>) = BitSet().apply { ids.forEach { set(it) } }.hashCode()
        assertEquals(hash(a), hash(b))
        install(a)
        assertEquals(b.map { it + 100 }, install(b).oldSet.iterator().asSequence().toList())
        assertEquals(a.size + b.size, calls.size)
    }

    @Test
    fun nonemptyTargetCannotReplaceEarlierVariableOrSeedCache() {
        val alias = DoublePointsToSet()
        alias.add(777)
        install(row, alias)
        val independent = install(row)
        assertTrue(alias.contains(777))
        assertEquals(row.size, independent.size())
        assertEquals(2 * row.size, calls.size)
        install(row, alias)
        assertEquals(3 * row.size, calls.size)
        install(row, snapshots = PagSnapshots())
        assertEquals(4 * row.size, calls.size)
    }

    @Test
    fun smallRowsKeepTheirInsertionOrder() {
        val small = (16 downTo 1).toSet()
        repeat(2) { assertEquals(small.map { it + 100 }, install(small).oldSet.iterator().asSequence().toList()) }
        assertEquals(32, calls.size)
    }
}
