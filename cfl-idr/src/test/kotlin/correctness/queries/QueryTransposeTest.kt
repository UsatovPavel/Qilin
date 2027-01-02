package correctness.queries

import org.cfl_idr_with_gll.refinement.QueryPaths
import org.cfl_idr_with_gll.sourcesByTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class QueryTransposeTest {
    private fun dense() = QueryPaths.Builder().apply {
        for (src in 0..127) {
            for (dst in 1000..1127) add(src, dst)
            add(src, 2000 + src)
        }
        // A longer row contains the whole intersection and another residual.
        for (dst in 1000..1127) add(128, dst)
        add(128, -1)
        add(128, 2000)
        // A shorter row adds just one source to one common target.
        add(129, 1000)
    }.build()

    @Test
    fun transposePreservesIndividualTails() {
        val paths = dense()
        val actual = paths.sourcesByTarget()
        assertEquals(paths.toSet().sourcesByTarget(), actual)
        assertEquals((0..129).toSet(), actual[1000])
        assertEquals(setOf(0, 128), actual[2000])
        assertEquals(null, actual[999])
    }

    @Test
    fun denseTargetsReuseAnImmutableCommonSet() {
        val result = dense().sourcesByTarget()
        assertSame(result[1001], result[1127])
        @Suppress("UNCHECKED_CAST", "PLATFORM_CLASS_MAPPED_TO_KOTLIN")
        val sources = result.getValue(1001) as java.util.Set<Int>
        assertFailsWith<UnsupportedOperationException> { sources.remove(0) }
    }

    private fun compare(paths: QueryPaths) {
        val expected = paths.groupBy({ it.target }, { it.source }).mapValues { it.value.toSet() }
        val actual = paths.sourcesByTarget()
        assertEquals(expected, actual)
        assertEquals(actual, expected)
        assertEquals(expected.hashCode(), actual.hashCode())
        assertEquals(actual, paths.sourcesByTarget())
        for ((target, values) in actual) {
            assertEquals(expected.getValue(target).size, values.toList().size)
            assertEquals(expected.getValue(target), values.toSet())
        }
    }

    @Test
    fun emptyDisjointAndTiedRows() {
        compare(QueryPaths.Builder().build())
        compare(QueryPaths.Builder().apply {
            for (s in 1..8) for (t in 1..4) add(s, s * 10 + t)
        }.build())
        val tied = QueryPaths.Builder().apply {
            for (s in 1..8) for (t in 1..4) add(s, t)
            for (s in 9..12) for (t in 5..12) add(s, t)
        }.build()
        compare(tied)
        val result = tied.sourcesByTarget()
        assertSame(result[5], result[12])
    }

    @Test
    fun equalLengthDoesNotProveCoverage() {
        val paths = QueryPaths.Builder().apply {
            for (s in 1..32) for (t in -10..10) if (s != 1 || t != 0) add(s, t)
            add(1, Int.MIN_VALUE)
            for (t in -11..11) if (t != -2) add(33, t)
            add(Int.MAX_VALUE, Int.MAX_VALUE)
        }.build().withEquivalentStarts(mapOf(2 to listOf(-1, -2)))
        compare(paths)
        val inverted = paths.sourcesByTarget()
        assertEquals(false, 33 in inverted.getValue(-2))
        assertEquals(false, 1 in inverted.getValue(0))
        assertEquals(true, 33 in inverted.getValue(0))
    }

    @Test
    fun mixedRowsAreLossless() {
        val rng = kotlin.random.Random(455)
        repeat(256) {
            val width = rng.nextInt(50)
            val paths = QueryPaths.Builder().apply {
                for (s in 1..rng.nextInt(30)) {
                    for (t in 0 until width) if (rng.nextInt(80) != 0) add(s, t)
                    repeat(rng.nextInt(6)) { add(s, rng.nextInt(-12, 12)) }
                }
            }.build()
            compare(paths)
        }
    }
}
